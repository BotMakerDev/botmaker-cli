// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.publish;

import com.botmaker.cli.catalog.ApprovedRelease;
import com.botmaker.cli.catalog.BotEntry;
import com.botmaker.cli.catalog.Catalog;
import com.botmaker.cli.catalog.Entry;
import com.botmaker.cli.catalog.EntryFacts;
import com.botmaker.cli.catalog.EntryGate;
import com.botmaker.cli.catalog.EntryPath;
import com.botmaker.cli.catalog.Fetched;
import com.botmaker.cli.catalog.Finding;
import com.botmaker.cli.catalog.Platform;
import com.botmaker.cli.catalog.PluginEntry;
import com.botmaker.cli.catalog.PomFacts;
import com.botmaker.cli.bmk.BotFiles;
import com.botmaker.cli.project.Poms;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * A plugin or a bot published from its folder and listed in the catalog: the one implementation the cli's
 * {@code plugin publish} and {@code bot publish}, sluice's release and Studio's Publish call (2026-10-24).
 *
 * <h2>The steps, each refusing before the next</h2>
 * <ol>
 *   <li><b>Repository</b>: the folder's {@code origin} ({@link PublishTarget}).</li>
 *   <li><b>Version</b>: {@link NextVersion}. One the catalog lists already ends the run, listing nothing.</li>
 *   <li><b>Local check</b>, for a {@link NextVersion.Listing#NEW NEW} version only: a clean tree, the kind's own
 *       {@link Checks#folder checks}, the entry's owner (a listed entry belongs to whoever controls it), and a
 *       plugin's {@code <parent>} at a release. A failure tags nothing. {@code --dry-run} stops here.</li>
 *   <li><b>Release</b>: a plugin's JitPack build ({@link JitpackFiles}) written and committed when the folder's
 *       differs from this jar's, {@code HEAD} pushed (the repository created first for a bot with no {@code origin}), the
 *       tag made and pushed, the GitHub Release made as the signed-in user. Each part is skipped when already
 *       done, so a re-run after a failure finishes it.</li>
 *   <li><b>A plugin waits for JitPack</b> ({@link Jitpack#waitFor}; a build that failed is broken for good) and
 *       its jar is {@link Checks#published checked} as the catalog's check will build it. <b>A bot attaches its
 *       {@code .bmk}</b> to the release ({@link PublishHost#bmk}, {@link PublishHost#uploadAsset}), pinned as
 *       {@code bmkSha256}; the catalog's check rebuilds it from the commit.</li>
 *   <li><b>Pull request</b>: the release pinned ({@link ApprovedRelease}), appended to the entry or a new one,
 *       the catalog's rules 2–5 run on it here, then {@link CatalogPr#open}.</li>
 * </ol>
 *
 * <p>Prints nothing: progress goes to the {@link Listener}, every side effect through the {@link PublishHost} (the
 * cli's runs {@code git} and {@code gh}, Studio's JGit and its own sign-in), and a refusal is the {@link Outcome}
 * returned.
 */
public final class Publish {

    /** How a publish ended. */
    public sealed interface Outcome {

        /** The pull request is open (or already read so: then no URL); the catalog's checks merge it. */
        record Opened(Entry entry, String tag, Optional<String> pullRequest) implements Outcome {}

        /** The catalog approved this tag already; nothing was done. */
        record AlreadyListed(String repo, String tag) implements Outcome {}

        /** {@code --dry-run}: what a real run would list, after the local check passed. */
        record WouldList(String repo, String tag, NextVersion.Listing listing) implements Outcome {}

        /** Stopped, saying why and what to do; {@code why} is for a caller with words of its own. */
        record Refused(Refusal.Why why, String reason) implements Outcome {

            public Refused(String reason) {
                this(Refusal.Why.OTHER, reason);
            }
        }
    }

    /** Where Studio keeps a saved state: possibly broken code, never a release. */
    public static final String SAVED_BRANCH = "botmaker/saved/";

    private static final Duration PIN_EVERY = Duration.ofSeconds(5);
    private static final int PIN_TRIES = 6;

    private final EntryFacts facts;
    private final CatalogPr.Reader catalog;
    private final Checks checks;
    private final Jitpack.Probe jitpack;
    private final Jitpack.Sleeper sleeper;

    /**
     * @param sleeper how the JitPack wait and the pin's retries pass time; one that answers {@code false} stops
     *                the publish there
     */
    public Publish(EntryFacts facts, CatalogPr.Reader catalog, Checks checks, Jitpack.Probe jitpack,
                   Jitpack.Sleeper sleeper) {
        this.facts = facts;
        this.catalog = catalog;
        this.checks = checks;
        this.jitpack = jitpack;
        this.sleeper = sleeper;
    }

    public Outcome run(PublishRequest request, Listener listener, PublishHost host) {
        try {
            if (host.branch().filter(b -> b.startsWith(SAVED_BRANCH)).isPresent()) {
                return new Outcome.Refused("this is a saved state, not your bot's line: switch back to your branch.");
            }
            return steps(request, listener, host);
        } catch (Refusal e) {
            return new Outcome.Refused(e.why(), e.getMessage());
        } catch (UncheckedIOException e) {
            return new Outcome.Refused("could not reach GitHub: " + e.getCause().getMessage());
        }
    }

    private Outcome steps(PublishRequest request, Listener listener, PublishHost host) throws Refusal {
        PublishHost.Account account = host.account()
                .orElseThrow(() -> new Refusal("nobody is signed in to GitHub (`gh auth login`, or Studio's Sign in)."));
        String login = account.login();
        PublishTarget target = PublishTarget.of(request.dir(), request.kind(), request.repo(), login, host);
        String repo = target.repo();
        if (!target.create() && facts.repo(repo).isEmpty()) {
            throw new Refusal(repo + " is not a public repository on GitHub, and the catalog lists public ones.");
        }
        if (target.create() && host.repositoryExists(repo)) {
            throw new Refusal(repo + " already exists, and this folder has no origin pointing at it. Set origin to it"
                    + " if it is yours (`git remote add origin …`), or pass another --repo.");
        }
        EntryPath path = knownPath(target);
        Optional<Entry> listed = readable(catalog.listed(path));
        NextVersion version = NextVersion.decide(request.bump(), request.tag(), listed, repo, facts, host);
        String tag = version.tag();
        if (lists(listed, tag)) return new Outcome.AlreadyListed(repo, tag);
        if (listed.isEmpty() && !CatalogPr.admin(account, catalog)) formerName(repo, target.create());
        boolean fresh = version.listing() == NextVersion.Listing.NEW;
        listener.step(fresh ? "Publishing " + repo + " " + tag + "." : repo + " " + tag + " is released already;"
                + " listing it.");

        if (fresh) {
            if (!target.fresh() && !host.clean()) {
                throw new Refusal("the working tree has uncommitted changes, and what gets published is a commit."
                        + " Commit or stash them, then re-run.");
            }
            Checks.Result folder = checks.folder(target, listener);
            if (folder.refusal().isPresent()) {
                throw new Refusal(folder.refusal().get() + " Nothing was tagged: the catalog runs these same checks.");
            }
            owner(path, listed, repo, account);
            if (target.kind() == EntryPath.Kind.PLUGIN) releasedParent(target.dir());
        }
        // A bot too (2026-12-14): another bot calls a release of it, which the core resolves from JitPack.
        Map<String, String> build = fresh ? JitpackFiles.stale(target.dir()) : Map.of();
        Optional<String> platformsPom = fresh && target.kind() == EntryPath.Kind.BOT
                ? platformsPom(target.dir(), request.platforms()) : Optional.empty();
        if (fresh) tagHolds(target.dir(), tag, build, platformsPom, host);
        if (request.dryRun()) {
            if (!build.isEmpty()) listener.step("Would write and commit " + String.join(", ", build.keySet()) + ".");
            if (platformsPom.isPresent()) listener.step("Would write and commit the pom's " + Platform.PROPERTY + ".");
            return new Outcome.WouldList(repo, tag, version.listing());
        }
        if (!build.isEmpty()) {
            listener.step("Writing " + String.join(", ", build.keySet()) + ", the JitPack build this botmaker carries.");
            host.commitFiles("Build on JitPack with BotMaker's build script", build);
        }
        if (platformsPom.isPresent()) {
            listener.step("Writing " + Platform.PROPERTY + " = " + Platform.write(request.platforms()) + " to the pom.");
            host.commitFiles("List the systems this bot runs on", Map.of("pom.xml", platformsPom.get()));
        }
        if (fresh) release(target, tag, host);

        Optional<ApprovedRelease> pinned;
        if (target.kind() == EntryPath.Kind.PLUGIN) {
            String coordinate = facts.repo(repo).map(r -> facts.pluginCoordinate(r, tag))
                    .orElseThrow(() -> new Refusal(repo + " is not a public repository on GitHub."));
            built(coordinate, tag, listener);
            Checks.Result jar = checks.published(coordinate + ":" + tag, listener);
            if (jar.refusal().isPresent()) {
                throw new Refusal("the jar JitPack built for " + tag + " does not pass the checks the catalog runs: "
                        + jar.refusal().get() + " Fix it and publish the next version.");
            }
            pinned = pin(() -> ApprovedRelease.pinPlugin(facts, repo, tag));
        } else {
            // The catalog rebuilds the .bmk, which holds the repository's name, from the entry's spelling of it.
            Optional<String> bmk = attachBmk(path.key(), tag, listener, host);
            pinned = pin(() -> ApprovedRelease.pinBot(facts, repo, tag, bmk));
        }
        ApprovedRelease release = pinned.orElseThrow(() -> new Refusal("released " + tag + ", but GitHub or JitPack"
                + " does not show it yet, so it cannot be pinned. Re-run in a minute: the run lists " + tag + "."));
        Entry entry = listed.map(e -> e.appended(release)).orElseGet(() -> {
            Entry created = target.kind() == EntryPath.Kind.PLUGIN ? new PluginEntry(repo, List.of(release))
                    : new BotEntry(repo, List.of(release), false);
            return facts.repo(repo).map(created::identified).orElse(created);
        });

        List<Finding> findings = EntryGate.checkEntry(entry, EntryPath.of(entry), login,
                listed.isPresent() && CatalogPr.admin(account, catalog), listed, facts);
        findings.stream().filter(f -> f.severity() != Finding.Severity.ERROR).forEach(f -> listener.warn(f.message()));
        List<String> errors = findings.stream().filter(f -> f.severity() == Finding.Severity.ERROR)
                .map(Finding::message).toList();
        if (!errors.isEmpty()) {
            throw new Refusal("released " + tag + ", but the catalog would refuse the entry; no pull request opened:\n"
                    + String.join("\n", errors));
        }
        Optional<String> url = host.pullRequest(CatalogPr.Change.put(entry, request.command()), account, listener);
        return new Outcome.Opened(entry, tag, url);
    }

    /**
     * What the catalog holds, or empty when it holds none. A file this version cannot read is no missing one: the
     * publish would write over it.
     */
    private static <T> Optional<T> readable(Fetched<T> file) throws Refusal {
        return file.orThrow(why -> new Refusal("the catalog's " + why + ". Nothing was published; update BotMaker, then"
                + " re-run."));
    }

    /**
     * Refuses a {@code tag} that is there already when files are still to be committed: the commit would go past the
     * tag, which would be published without them.
     */
    private static void tagHolds(Path dir, String tag, Map<String, String> build, Optional<String> platformsPom,
                                 PublishHost host) throws Refusal {
        List<String> files = Stream.concat(build.keySet().stream()
                        .filter(path -> !JitpackFiles.sameButLineBreaks(dir, path, build.get(path))),
                platformsPom.stream().map(pom -> "pom.xml")).toList();
        if (files.isEmpty() || host.tagCommit(tag).isEmpty()) return;
        throw new Refusal("this commit is tagged " + tag + " already, and the tag lacks what a publish writes to "
                + String.join(", ", files) + ". Commit these files and use the next version: a publish given the next"
                + " version's tag writes and commits them itself. Nothing was published.");
    }

    /**
     * The entry's path, from its repository: a plugin's file is named like a bot's (2026-10-27). One the catalog
     * lists already is spelled as its row is, since GitHub ignores a repository's case and a file name does not.
     */
    private EntryPath knownPath(PublishTarget target) throws Refusal {
        String repo = readable(catalog.catalog()).stream()
                .flatMap(c -> target.kind() == EntryPath.Kind.BOT ? c.bots().stream().map(Catalog.Bot::repo)
                        : c.plugins().stream().map(Catalog.Plugin::repo))
                .filter(listed -> listed.equalsIgnoreCase(target.repo())).findFirst().orElse(target.repo());
        String file = target.kind() == EntryPath.Kind.BOT ? EntryPath.bot(repo) : EntryPath.plugin(repo);
        return EntryPath.parse(file).orElseThrow(() -> new Refusal(target.repo() + " cannot be listed: the catalog"
                + " names an entry's file after owner/name, and this one does not fit (letters, digits, '.', '-' and"
                + " '_')."));
    }

    /**
     * The bot's pom with {@code platforms} as its {@link Platform#PROPERTY}, or empty when none was asked or the pom
     * already says the same (a pom naming none means every known system, so all three ticked changes nothing).
     */
    static Optional<String> platformsPom(Path dir, List<Platform> platforms) throws Refusal {
        if (platforms.isEmpty()) return Optional.empty();
        Path pom = dir.resolve("pom.xml");
        try {
            // A pom also naming a system nobody knows is rewritten: the catalog would refuse it after the tag.
            String named = Poms.properties(pom).get(Platform.PROPERTY);
            if (Platform.unknownIds(named).isEmpty()
                    && PomFacts.platforms(pom).equals(Platform.parse(Platform.write(platforms)))) {
                return Optional.empty();
            }
            Path copy = Files.createTempFile("publish-pom", ".xml");
            try {
                Files.copy(pom, copy, StandardCopyOption.REPLACE_EXISTING);
                Poms.setProperty(copy, Platform.PROPERTY, Platform.write(platforms));
                return Optional.of(Files.readString(copy));
            } finally {
                Files.deleteIfExists(copy);
            }
        } catch (IOException e) {
            throw new Refusal("could not write the systems this bot runs on to its pom: " + e.getMessage());
        }
    }

    /**
     * A plugin is tagged on a released parent only: JitPack serves no {@code -SNAPSHOT}, so the tag would build
     * {@code Error}, and a tag that did is broken for good. A pom that does not read is left to the folder's checks.
     */
    private static void releasedParent(Path dir) throws Refusal {
        Optional<Poms.Dependency> parent;
        try {
            parent = Poms.parent(dir.resolve("pom.xml"));
        } catch (IOException unreadable) {
            return;
        }
        if (parent.isPresent() && parent.get().version().endsWith("-SNAPSHOT")) {
            throw new Refusal("the pom's <parent> is " + parent.get().coordinate() + ":" + parent.get().version()
                    + ", which JitPack never serves. Run `botmaker plugin upgrade` to name its newest release, commit,"
                    + " then re-run. Nothing was tagged.");
        }
    }

    private static boolean lists(Optional<Entry> listed, String tag) {
        return listed.flatMap(e -> e.release(tag)).isPresent();
    }

    /**
     * The catalog's rule on a new entry's name before anything is tagged (2026-12-25): it is none another listing had
     * formerly or holds for another repository, unless both are one repository. A repository {@code toCreate} is not asked for: {@link GitHubFacts}
     * would keep the answer "none".
     */
    private void formerName(String repo, boolean toCreate) throws Refusal {
        for (String path : List.of(EntryPath.bot(repo), EntryPath.plugin(repo))) {
            Optional<EntryPath> named = EntryPath.parse(path);
            Optional<Entry> held = named.isPresent() ? readable(catalog.listed(named.get())) : Optional.empty();
            if (held.isPresent() && (toCreate ? held.get().repositoryId() != 0
                    : EntryGate.isAnotherRepository(held.get(), facts))) {
                throw new Refusal("the catalog lists another repository at " + repo + " (repository id "
                        + held.get().repositoryId() + "), and only an admin lists this one under that name."
                        + " Nothing was published.");
            }
        }
        Optional<Catalog> index = readable(catalog.catalog());
        if (index.isEmpty()) return;
        List<String> holders = Stream.concat(
                index.get().plugins().stream().filter(p -> p.formerly().stream().anyMatch(repo::equalsIgnoreCase))
                        .map(Catalog.Plugin::repo),
                index.get().bots().stream().filter(b -> b.formerly().stream().anyMatch(repo::equalsIgnoreCase))
                        .map(Catalog.Bot::repo)).toList();
        for (String holder : holders) {
            if (!toCreate && facts.repo(holder).flatMap(is -> facts.repo(repo).map(is::sameAs)).orElse(false)) {
                continue;
            }
            throw new Refusal(holder + ", which the catalog lists, was formerly " + repo + ", and only an admin"
                    + " lists another repository under that name. Nothing was published.");
        }
    }

    /**
     * Rule 4 before anything is tagged: a listed entry keeps its repository and belongs to whoever controls it, or to
     * an admin (the catalog's own exception).
     */
    private void owner(EntryPath path, Optional<Entry> listed, String repo, PublishHost.Account account)
            throws Refusal {
        if (listed.isEmpty()) return;
        String login = account.login();
        Entry held = listed.get();
        if (!held.repo().equalsIgnoreCase(repo)) {
            throw new Refusal("the catalog lists " + path.key() + " for " + held.repo() + ", not " + repo + ", and a"
                    + " listed entry keeps its repository. Nothing was tagged.");
        }
        if (EntryGate.isAnotherRepository(held, facts)) {
            throw new Refusal(EntryGate.anotherRepository(held) + " Nothing was tagged.");
        }
        if (!EntryGate.controls(login, held, facts) && !CatalogPr.admin(account, catalog)) {
            throw new Refusal(path.key() + "'s entry belongs to whoever controls " + held.repo() + ", and " + login
                    + " neither made its release " + held.newest().tag() + " nor owns it. Nothing was tagged.");
        }
    }

    /** Step 4. Each part skipped when it is done already, so a re-run after a failure finishes the release. */
    private static void release(PublishTarget target, String tag, PublishHost host) throws Refusal {
        String repo = target.repo();
        if (target.fresh()) host.firstCommit();
        if (target.create()) {
            host.createRepository(repo);
        } else {
            host.pushHead();
        }
        host.tag(tag);
        if (!host.releaseExists(repo, tag)) host.release(repo, tag);
    }

    /**
     * Step 5 for a bot (2026-10-25): its {@code .bmk} written from {@code HEAD} and attached to the release, its
     * sha256 what the release pins. Replaced when a re-run attaches it again: the same commit writes the same bytes.
     * A folder past the tag lists it without one, since a {@code .bmk} is made from the tagged commit.
     */
    private static Optional<String> attachBmk(String repo, String tag, Listener listener, PublishHost host)
            throws Refusal {
        if (!host.tagsAtHead().contains(tag)) {
            listener.warn(tag + " is listed without a .bmk: the folder is past that tag, and a .bmk is made from the"
                    + " tagged commit.");
            return Optional.empty();
        }
        // Its jars are resolved from the folder's pom, its files read from the commit: a changed pom would give a
        // file the catalog's rebuild of the commit refuses.
        if (!host.clean()) {
            throw new Refusal("released " + tag + ", but the working tree has uncommitted changes, and the .bmk is"
                    + " made from the commit. Commit or stash them, then re-run: the run lists " + tag + ".");
        }
        listener.step("Attaching the bot's .bmk to " + tag + ".");
        Path out = null;
        Path file = null;
        try {
            out = Files.createTempDirectory("botmaker-bmk");
            file = host.bmk(repo, tag, out);
            String sha = BotFiles.sha256(file);
            host.uploadAsset(repo, tag, file);
            return Optional.of(sha);
        } catch (Refusal e) {
            throw new Refusal("released " + tag + ", but " + e.getMessage() + " No pull request was opened; re-run"
                    + " once it is fixed (a fix that needs a commit goes in the next version).");
        } catch (IOException e) {
            throw new Refusal("released " + tag + ", but its .bmk could not be written: " + e.getMessage());
        } finally {
            try {
                if (file != null) Files.deleteIfExists(file);
                if (out != null) Files.deleteIfExists(out);
            } catch (IOException ignored) {
                // a temporary folder left behind
            }
        }
    }

    /** Step 5's wait: only a built jar goes on. A build that failed is broken for good; its log says why. */
    private void built(String coordinate, String tag, Listener listener) throws Refusal {
        int colon = coordinate.indexOf(':');
        Jitpack.Waited waited = Jitpack.waitFor(coordinate.substring(0, colon), coordinate.substring(colon + 1), tag,
                listener::step, () -> false, sleeper, jitpack);
        switch (waited.build()) {
            case BUILT -> { }
            case FAILED -> throw new Refusal("JitPack failed to build " + tag + ": " + waited.detail()
                    + waited.logUrl().map(url -> " The build log: " + url).orElse("")
                    + ". A tag JitPack built Error stays broken: fix it, commit, and publish the next version."
                    + " No pull request was opened.");
            case TIMEOUT -> throw new Refusal("JitPack has not built " + tag + " after 10 minutes. Re-run once it"
                    + " has: the run lists " + tag + " without tagging again.");
            case STOPPED -> throw new Refusal("stopped while JitPack built " + tag + ". Re-run to list it.");
        }
    }

    /** The pins, retried a little: GitHub's API can answer a few seconds behind a tag just pushed. */
    private Optional<ApprovedRelease> pin(Supplier<Optional<ApprovedRelease>> pins) {
        for (int attempt = 0; ; attempt++) {
            Optional<ApprovedRelease> pinned = pins.get();
            if (pinned.isPresent() || attempt + 1 >= PIN_TRIES || !sleeper.sleep(PIN_EVERY)) return pinned;
        }
    }
}
