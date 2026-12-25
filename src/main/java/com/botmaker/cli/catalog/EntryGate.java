// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.Console;
import com.botmaker.cli.Mvn;
import com.botmaker.cli.Subjects;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The catalog's check on a pull request (validate.yml), and the same rules before one is opened.
 *
 * <p>Nobody reads a pull request after this: one that passes is merged by {@link ListingPolicy}'s workflow. The
 * shared rules, in the spec's numbering:
 *
 * <ol>
 *   <li>The pull request changes exactly one entry path, and it is no symbolic link; or it is a {@link Change.Move},
 *       one entry file removed and one added, which only follows a rename or a transfer GitHub made (spec § 3).</li>
 *   <li>The file's name is what its content claims, its JSON is the schema, and no other entry's path differs
 *       from it only by case (GitHub ignores case in a slug, a checkout on macOS or Windows too). Against the
 *       catalog's copy it is one {@link Change}: a new entry with one release, one release appended, releases
 *       removed, one release yanked or unyanked, or a bot's {@code detached} alone. An approved release is never
 *       otherwise edited or reordered, and an entry's {@code repo} and {@code formerly} change only by a move. A new
 *       entry carries GitHub's ids for its repository and owner, which only a move's new owner changes, and takes no
 *       name another entry had formerly unless an admin lists it (2026-12-25).</li>
 *   <li>The pull request's author controls the repository: they made the GitHub Release the change approves, which
 *       needs push access. A release made by {@value #ACTIONS_BOT} falls back to "the author is the repository's
 *       owner", which an organisation releasing from CI never is.</li>
 *   <li>An existing entry changes or goes only by whoever controls the <b>base</b> copy's repository (its newest
 *       release), so an entry never moves to somebody else's repository. The repository is the one with the entry's
 *       {@code repositoryId}: when its name is another one now, no release is approved, by an admin neither.</li>
 *   <li>The approved release is published (not a draft, not a prerelease) and its tag points at the pinned
 *       {@code commit} ({@link ApprovedRelease}).</li>
 * </ol>
 *
 * <p><b>An admin may change anyone's entry</b> (2026-10-23, the dashboard's edits): when the author's account id
 * is an admin in the base {@code publishers.json}, rules 3 and 4 pass. Rules 1, 2 and 5 and the kind's checks
 * still run, so an admin lists only a published release that builds. A pull request that changes only
 * {@code publishers.json} is {@link PublishersCheck}'s, one that changes one advisory {@link AdvisoryCheck}'s
 * (2026-11-21).
 *
 * <p>The kind's own rules follow in {@link BotChecks} and {@link PluginChecks}, on the approved release only:
 * releases already approved are not rebuilt. No command-line library (picocli is {@code optional} here), and the
 * changed paths may arrive as {@code @file}, since a pull request chooses its own file names and a shell must never
 * see them.
 *
 * <pre>
 * java -cp … com.botmaker.cli.catalog.EntryGate &lt;head-root&gt; --author &lt;login&gt; [--author-id &lt;id&gt;]
 *      [--base &lt;base-root&gt;] [--part all|rules|kind] (@changed.txt | -- &lt;changed-path&gt;…)
 * </pre>
 *
 * <p>Exit code: {@code 0} passes, {@code 1} refused, {@code 2} bad invocation.
 */
public final class EntryGate {

    /** Who a release made by a GitHub Action is authored by. */
    public static final String ACTIONS_BOT = "github-actions[bot]";

    /** A tag git and a URL both carry as is. */
    public static final Pattern TAG =Pattern.compile("[A-Za-z0-9_][A-Za-z0-9._+-]{0,99}");

    /**
     * A pull request as the check sees it.
     *
     * @param head    the pull request's tree
     * @param base    the tree it merges into; without it an edit cannot be told from a takeover, so every change
     *                to an existing entry is refused
     * @param changed the changed paths, as git names them
     * @param author   the pull request author's login
     * @param authorId the author's GitHub account id, what {@code publishers.json} names; {@code 0} when unknown,
     *                 which is never an admin
     */
    public record Request(Path head, Optional<Path> base, List<String> changed, String author, long authorId) {
        public Request {
            base = base == null ? Optional.empty() : base;
            changed = List.copyOf(changed);
            author = author == null ? "" : author.trim();
        }
    }

    /** What a pull request does to one entry the catalog holds (or does not), the only changes rule 2 allows. */
    public sealed interface Change {

        /** A new entry, listing the one release it approves. */
        record Create(ApprovedRelease release) implements Change {}

        /** {@code release} approved after the ones already listed. */
        record Append(ApprovedRelease release) implements Change {}

        /** These tags no longer approved; the others kept, in order. The whole entry goes by deleting its file. */
        record Remove(List<String> tags) implements Change {
            public Remove {
                tags = List.copyOf(tags);
            }
        }

        /** A bot's {@code detached} changed, its releases kept. */
        record Detach(boolean detached) implements Change {}

        /** The release at {@code tag} pulled for {@code why}, nothing else changed (spec § 4). */
        record Yank(String tag, ApprovedRelease.Yanked why) implements Change {}

        /** The release at {@code tag} no longer pulled, nothing else changed. */
        record Unyank(String tag) implements Change {}

        /**
         * The entry's file renamed after its repository, which GitHub renamed or transferred from {@code from}: its
         * {@code repo} the new slug, {@code from} appended to {@code formerly}, nothing else changed (spec § 3).
         */
        record Move(String from) implements Change {}

        /** The release the change approves: what rules 3 and 5 and the kind's checks run on. */
        default Optional<ApprovedRelease> approves() {
            return switch (this) {
                case Create create -> Optional.of(create.release());
                case Append append -> Optional.of(append.release());
                case Remove ignored -> Optional.empty();
                case Detach ignored -> Optional.empty();
                case Yank ignored -> Optional.empty();
                case Unyank ignored -> Optional.empty();
                case Move ignored -> Optional.empty();
            };
        }

        /**
         * The {@link Move} from {@code held} to {@code head}, the entry at the new path.
         *
         * @throws Refused when anything but {@code repo} and an appended {@code formerly} changed
         */
        static Move moved(Entry held, Entry head) throws Refused {
            if (head.repo().equalsIgnoreCase(held.repo())) {
                throw new Refused("a move only follows a new owner or name; " + held.repo() + " and " + head.repo()
                        + " differ only by case, which GitHub reads as one repository.");
            }
            // The ids first: an entry holds both or neither, so one with the held id and no owner cannot be made.
            if (held.repositoryId() != head.repositoryId()
                    || !held.moved(head.repo(), head.ownerId()).equals(head)) {
                throw new Refused("a move changes only \"repo\" to the new slug and appends " + held.repo()
                        + " to \"formerly\", with the new owner's \"ownerId\"; the releases and the rest stay as"
                        + " approved.");
            }
            return new Move(held.repo());
        }

        /**
         * What {@code head} does to {@code base}, the catalog's copy at the same path.
         *
         * @throws Refused when it is none of the allowed changes, saying why
         */
        static Change between(Optional<? extends Entry> base, Entry head) throws Refused {
            List<ApprovedRelease> now = head.releases();
            if (base.isEmpty()) {
                // Only a move writes "formerly": a new entry naming one would take over a slug it never was.
                if (!head.formerly().isEmpty()) {
                    throw new Refused("a new entry names no \"formerly\"; only a move, after GitHub renamed or "
                            + "transferred a listed repository, adds one.");
                }
                if (now.size() == 1 && now.getFirst().yanked() != null) {
                    throw new Refused("a new release is never listed yanked.");
                }
                if (now.size() == 1) return new Create(now.getFirst());
                throw new Refused("a new entry lists one release, the one its pull request approves; this one lists "
                        + now.size() + ".");
            }
            Entry held = base.get();
            if (!held.repo().equals(head.repo())) {
                throw new Refused("a listed entry keeps its repository " + held.repo() + "; it cannot become "
                        + head.repo() + ".");
            }
            if (!held.formerly().equals(head.formerly())) {
                throw new Refused("\"formerly\" changes only with a move, when GitHub renamed or transferred the"
                        + " repository.");
            }
            if (held.repositoryId() != head.repositoryId() || held.ownerId() != head.ownerId()) {
                throw new Refused("a listed entry keeps its \"repositoryId\" and \"ownerId\" as the catalog holds"
                        + " them. Publish with the newest botmaker, which carries them over.");
            }
            List<ApprovedRelease> before = held.releases();
            boolean detach = held instanceof BotEntry bot && head instanceof BotEntry next && bot.detached() != next.detached();
            if (now.equals(before)) {
                if (detach) return new Detach(((BotEntry) head).detached());
                throw new Refused("changes nothing the entry holds.");
            }
            if (detach) {
                throw new Refused("\"detached\" changes in a pull request of its own, with the releases kept.");
            }
            Optional<Change> pulled = pulled(before, now);
            if (pulled.isPresent()) return pulled.get();
            if (now.size() == before.size() + 1 && now.subList(0, before.size()).equals(before)) {
                if (now.getLast().yanked() != null) throw new Refused("a new release is never listed yanked.");
                return new Append(now.getLast());
            }
            if (now.size() < before.size() && keepsOrder(before, now)) {
                Set<String> kept = now.stream().map(ApprovedRelease::tag).collect(Collectors.toSet());
                return new Remove(before.stream().map(ApprovedRelease::tag).filter(t -> !kept.contains(t)).toList());
            }
            for (ApprovedRelease release : now) {
                Optional<ApprovedRelease> was = held.release(release.tag());
                if (was.isPresent() && !was.get().equals(release)) {
                    throw new Refused("release " + release.tag() + " was edited; an approved release is never"
                            + " edited or reordered.");
                }
            }
            throw new Refused("an approved release is never edited or reordered: a pull request appends one release"
                    + " at the end, or removes some.");
        }

        /**
         * A {@link Yank} or {@link Unyank} when {@code now} is {@code before} with only one release's {@code yanked}
         * changed; empty when anything else differs, which the caller then names.
         */
        private static Optional<Change> pulled(List<ApprovedRelease> before, List<ApprovedRelease> now)
                throws Refused {
            if (now.size() != before.size()) return Optional.empty();
            List<Integer> changed = new ArrayList<>();
            for (int i = 0; i < now.size(); i++) {
                ApprovedRelease was = before.get(i);
                ApprovedRelease is = now.get(i);
                if (was.equals(is)) continue;
                if (!was.unyank().equals(is.unyank())) return Optional.empty();
                changed.add(i);
            }
            if (changed.size() != 1) {
                throw new Refused("a pull request yanks or unyanks one release; this one changes " + changed.size()
                        + ".");
            }
            ApprovedRelease was = before.get(changed.getFirst());
            ApprovedRelease is = now.get(changed.getFirst());
            if (was.yanked() != null && is.yanked() != null) {
                throw new Refused("release " + is.tag() + " is already yanked; its reason stays as approved. Unyank"
                        + " it first to yank it again.");
            }
            return Optional.of(is.yanked() != null ? new Yank(is.tag(), is.yanked()) : new Unyank(is.tag()));
        }

        /** Whether {@code now} is {@code before} with some releases left out, the rest in order. */
        private static boolean keepsOrder(List<ApprovedRelease> before, List<ApprovedRelease> now) {
            int at = 0;
            for (ApprovedRelease release : before) {
                if (at < now.size() && now.get(at).equals(release)) at++;
            }
            return at == now.size();
        }
    }

    /** A change rule 2 does not allow; the message says why, for the author. */
    public static final class Refused extends Exception {
        Refused(String message) {
            super(message);
        }
    }

    /**
     * Which rules one run checks. validate.yml runs {@link #RULES} with its token and {@link #KIND} in a later step
     * without one, since it runs the entry's own code (a bot's build, a plugin's constructor); the author's own run
     * checks {@link #ALL}.
     */
    enum Part {
        ALL, RULES, KIND;

        static Optional<Part> fromId(String id) {
            return Stream.of(values()).filter(p -> p.name().equalsIgnoreCase(id)).findFirst();
        }
    }

    private EntryGate() {}

    public static void main(String[] args) {
        System.exit(run(args, GitHubFacts.anonymousOrToken()));
    }

    static int run(String[] args, EntryFacts facts) {
        Console console = new Console(false);
        Path head = null;
        Path base = null;
        String author = null;
        long authorId = 0;
        Optional<Part> part = Optional.of(Part.ALL);
        List<String> paths = new ArrayList<>();
        boolean stray = false;
        // Changed paths are file names a pull request chose, so none is ever read as a flag: they come after
        // `--`, or one per line in an @file.
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--")) {
                paths.addAll(List.of(args).subList(i + 1, args.length));
                break;
            }
            switch (args[i]) {
                case "--author" -> author = i + 1 < args.length ? args[++i] : null;
                case "--author-id" -> authorId = i + 1 < args.length ? accountId(args[++i]) : -1;
                case "--base" -> base = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--part" -> part = i + 1 < args.length ? Part.fromId(args[++i]) : Optional.empty();
                default -> {
                    if (head == null) head = Path.of(args[i]);
                    else if (args[i].startsWith("@") && paths.isEmpty()) paths.add(args[i]);
                    else stray = true;
                }
            }
        }
        if (stray || head == null || author == null || author.isBlank() || authorId < 0 || paths.isEmpty()
                || part.isEmpty()) {
            console.error("usage: EntryGate <head-root> --author <login> [--author-id <id>] [--base <base-root>]"
                    + " [--part all|rules|kind] (@changed.txt | -- <changed-path>...)");
            return 2;
        }
        List<String> changed;
        try {
            changed = changedPaths(paths);
        } catch (IOException e) {
            console.error("could not read the changed-path list: " + e.getMessage());
            return 2;
        }
        Request request = new Request(head.toAbsolutePath().normalize(),
                Optional.ofNullable(base).map(p -> p.toAbsolutePath().normalize()), changed, author, authorId);
        List<Finding> findings = new ArrayList<>(part.get() == Part.KIND ? oneEntry(request) : check(request, facts));
        if (!Finding.refused(findings) && part.get() != Part.RULES) {
            findings.addAll(kindChecks(request, facts, console));
        }
        for (Finding finding : findings) {
            String line = finding.path() + ": " + finding.message();
            if (finding.severity() == Finding.Severity.ERROR) console.error(line);
            else console.warn(line);
        }
        if (Finding.refused(findings)) {
            console.out("This pull request cannot be listed.");
            return 1;
        }
        console.out("The catalog's checks pass.");
        return 0;
    }

    /** Rules 1–5 for a pull request. Empty means the kind's own checks run next. */
    public static List<Finding> check(Request request, EntryFacts facts) {
        if (isMoveShape(request)) {
            try {
                return move(request, facts);
            } catch (UncheckedIOException e) {
                return List.of(Finding.error(String.join(", ", request.changed()), "could not reach GitHub: "
                        + e.getCause().getMessage() + ". Re-run the check."));
            }
        }
        if (request.changed().size() != 1) {
            return List.of(Finding.error(String.join(", ", request.changed()), "a pull request changes exactly one"
                    + " entry file, bots/<owner>__<repo>.json or plugins/<owner>__<repo>.json; this one changes "
                    + request.changed().size() + " paths."));
        }
        String path = request.changed().getFirst();
        Optional<String> advisory = Advisory.idOf(path);
        if (advisory.isPresent()) {
            return request.base().isEmpty()
                    ? List.of(Finding.error(path, "the check ran without --base, so who is an admin cannot be told."))
                    : AdvisoryCheck.check(request.head(), request.base().get(), request.authorId(), path,
                    advisory.get());
        }
        Optional<EntryPath> named = EntryPath.parse(path);
        if (named.isEmpty() && !path.equals(Publishers.FILE)) {
            return List.of(Finding.error(path, "not an entry path: a pull request changes one"
                    + " bots/<owner>__<repo>.json or plugins/<owner>__<repo>.json, nothing else."));
        }
        if (request.base().isEmpty()) {
            return List.of(Finding.error(path, "the check ran without --base, so whose entry this was cannot be"
                    + " told."));
        }
        if (named.isEmpty()) {
            return PublishersCheck.check(request.head(), request.base().get(), request.authorId());
        }
        try {
            return checkPath(request, named.get(), facts);
        } catch (UncheckedIOException e) {
            return List.of(Finding.error(path, "could not reach GitHub: " + e.getCause().getMessage()
                    + ". Re-run the check."));
        }
    }

    private static List<Finding> checkPath(Request request, EntryPath named, EntryFacts facts) {
        String path = named.path();
        Path base = request.base().orElseThrow();
        Optional<Entry> previous;
        try {
            previous = readIfPresent(base, named);
        } catch (IOException | IllegalArgumentException e) {
            return List.of(Finding.error(path, "the catalog's current copy of this file does not read, so whose"
                    + " entry it is cannot be told; the admin replaces it."));
        }
        boolean admin = isAdmin(base, request.authorId());
        Path file = request.head().resolve(path);
        if (Files.isSymbolicLink(file)) {
            return List.of(Finding.error(path, "a symbolic link; an entry is a plain JSON file."));
        }
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return previous.map(held -> admin ? List.<Finding>of() : removal(path, held, request.author(), facts))
                    .orElse(List.of(Finding.error(path, "removes a file the catalog does not hold.")));
        }
        Entry entry;
        try {
            entry = read(file, named.kind());
        } catch (IOException | IllegalArgumentException e) {
            return List.of(notTheSchema(path, named.kind()));
        }
        if (!named.matches(entry)) {
            return List.of(Finding.error(path, "the file name is what the entry names: rename it to "
                    + EntryPath.of(entry) + "."));
        }
        Optional<String> twin = caseTwin(base, named);
        if (twin.isPresent()) {
            return List.of(Finding.error(path, "the catalog already lists " + twin.get() + ", which differs only by"
                    + " case; GitHub reads both as one repository or one file."));
        }
        if (previous.isEmpty() && !admin) {
            Optional<Finding> former = formerName(base, entry, path, facts);
            if (former.isPresent()) return List.of(former.get());
        }
        return checkEntry(entry, path, request.author(), admin, previous, facts);
    }

    /** The refusal of a file that does not read as an entry of {@code kind}, naming the schema. */
    private static Finding notTheSchema(String path, EntryPath.Kind kind) {
        return Finding.error(path, "not an entry of this schema: " + (kind == EntryPath.Kind.BOT
                ? "{\"repo\", \"repositoryId\", \"ownerId\", \"releases\": [{\"tag\", \"commit\"[, \"bmkSha256\"][, \"yanked\": {\"reason\","
                + " \"at\"}]}, …]}, an optional \"detached\""
                : "{\"repo\", \"repositoryId\", \"ownerId\", \"releases\": [{\"tag\", \"commit\", \"jarSha256\","
                + " \"pomSha256\"[, \"yanked\": {\"reason\", \"at\"}]}, …]}")
                + " and an optional \"formerly\": [\"owner/name\", …], no tag twice, nothing else.");
    }

    /** Two entry paths of one kind: what a {@link Change.Move} changes, a file removed and one added. */
    private static boolean isMoveShape(Request request) {
        if (request.changed().size() != 2) return false;
        Optional<EntryPath> a = EntryPath.parse(request.changed().get(0));
        Optional<EntryPath> b = EntryPath.parse(request.changed().get(1));
        return a.isPresent() && b.isPresent() && a.get().kind() == b.get().kind();
    }

    /**
     * A {@link Change.Move}: one entry file removed and one added, contents equal but for {@code repo} and an
     * appended {@code formerly}, and GitHub resolving both slugs to one repository id, the new one its current
     * name. Nobody's control is asked: the move only follows what GitHub already did, so index.yml makes it.
     */
    private static List<Finding> move(Request request, EntryFacts facts) {
        String both = String.join(", ", request.changed());
        if (request.base().isEmpty()) {
            return List.of(Finding.error(both, "the check ran without --base, so whose entry this was cannot be"
                    + " told."));
        }
        Path base = request.base().get();
        EntryPath from = null;
        EntryPath to = null;
        for (String path : request.changed()) {
            EntryPath named = EntryPath.parse(path).orElseThrow();
            boolean held = Files.isRegularFile(base.resolve(path), LinkOption.NOFOLLOW_LINKS);
            boolean now = Files.exists(request.head().resolve(path), LinkOption.NOFOLLOW_LINKS);
            if (held && !now) from = named;
            else if (!held && now) to = named;
        }
        if (from == null || to == null) {
            return List.of(Finding.error(both, "a pull request changes exactly one entry file, or moves one: this"
                    + " one changes two that are not one file removed and one added."));
        }
        String path = to.path();
        if (Files.isSymbolicLink(request.head().resolve(path))) {
            return List.of(Finding.error(path, "a symbolic link; an entry is a plain JSON file."));
        }
        Entry held;
        Entry entry;
        try {
            held = read(base.resolve(from.path()), from.kind());
        } catch (IOException | IllegalArgumentException e) {
            return List.of(Finding.error(from.path(), "the catalog's current copy of this file does not read, so"
                    + " what moves cannot be told; the admin replaces it."));
        }
        try {
            entry = read(request.head().resolve(path), to.kind());
        } catch (IOException | IllegalArgumentException e) {
            return List.of(notTheSchema(path, to.kind()));
        }
        if (!to.matches(entry)) {
            return List.of(Finding.error(path, "the file name is what the entry names: rename it to "
                    + EntryPath.of(entry) + "."));
        }
        try {
            Change.moved(held, entry);
        } catch (Refused e) {
            return List.of(Finding.error(path, e.getMessage()));
        }
        Optional<String> twin = caseTwin(base, to);
        if (twin.isPresent()) {
            return List.of(Finding.error(path, "the catalog already lists " + twin.get() + ", which differs only by"
                    + " case; GitHub reads both as one repository or one file."));
        }
        Optional<EntryFacts.Repo> was = facts.repo(held.repo());
        Optional<EntryFacts.Repo> is = facts.repo(entry.repo());
        if (was.isEmpty() || is.isEmpty() || !was.get().sameAs(is.get())) {
            return List.of(Finding.error(path, "GitHub does not resolve " + held.repo() + " and " + entry.repo()
                    + " to one repository, so this is no move: list the new repository as an entry of its own."));
        }
        if (!held.isListed(was.get())) return List.of(Finding.error(path, anotherRepository(held)));
        if (!is.get().slug().equalsIgnoreCase(entry.repo())) {
            return List.of(Finding.error(path, "GitHub names this repository " + is.get().slug() + " now; move the"
                    + " entry there."));
        }
        if (entry.repositoryId() != 0 && entry.ownerId() != is.get().ownerId()) {
            return List.of(Finding.error(path, "\"ownerId\" is GitHub's number for who owns " + entry.repo()
                    + " now, " + is.get().ownerId() + "."));
        }
        if (isAdmin(base, request.authorId())) return List.of();
        return formerName(base, entry, path, facts).map(List::of).orElse(List.of());
    }

    /**
     * The refusal of {@code entry} at a name another entry of {@code root} had before a move (2026-12-25): whoever
     * installed that one knows it by this name too. None when both are one repository, listed as a bot and as a plugin
     * or named back.
     */
    private static Optional<Finding> formerName(Path root, Entry entry, String path, EntryFacts facts) {
        List<Entry> entries;
        try {
            entries = CatalogBuilder.entries(root);
        } catch (IOException e) {
            return Optional.of(Finding.error(path, "the catalog's entries could not be read, so whether another one"
                    + " had this name cannot be told: " + e.getMessage()));
        }
        return formerHolder(entries, entry.repo(), facts).map(other -> Finding.error(path, other.repo()
                + ", which the catalog lists, was formerly " + entry.repo() + ". Only an admin lists another repository"
                + " under that name."))
                .or(() -> lostHolder(entries, entry.repo(), facts)
                        .map(other -> Finding.error(path, anotherRepository(other))));
    }

    /**
     * The entry among {@code entries}, a bot or a plugin, listed at {@code slug} for another repository than the one
     * there now: whoever installed it knows it by this name still.
     */
    static Optional<Entry> lostHolder(List<Entry> entries, String slug, EntryFacts facts) {
        return entries.stream().filter(e -> e.repo().equalsIgnoreCase(slug))
                .filter(e -> isAnotherRepository(e, facts)).findFirst();
    }

    /** The entry among {@code entries} that was {@code slug} before a move and is not the repository there now. */
    static Optional<Entry> formerHolder(List<Entry> entries, String slug, EntryFacts facts) {
        return entries.stream().filter(e -> e.formerly().stream().anyMatch(slug::equalsIgnoreCase))
                .filter(e -> !facts.repo(e.repo()).filter(e::isListed)
                        .flatMap(is -> facts.repo(slug).map(is::sameAs)).orElse(false))
                .findFirst();
    }

    /**
     * Rules 2–5 on one entry with no pull request around it: what {@code bot publish} and {@code plugin publish}
     * run before they open one, so the author meets a refusal on their own machine.
     *
     * @param previous the entry the catalog holds at this path today
     */
    public static List<Finding> checkEntry(Entry entry, String path, String author, Optional<? extends Entry> previous,
                                           EntryFacts facts) {
        return checkEntry(entry, path, author, false, previous, facts);
    }

    /** {@link #checkEntry(Entry, String, String, Optional, EntryFacts)}, with rules 3 and 4 passed for an admin. */
    public static List<Finding> checkEntry(Entry entry, String path, String author, boolean admin,
                                    Optional<? extends Entry> previous, EntryFacts facts) {
        List<Finding> findings = new ArrayList<>();
        if (!Entry.isSlug(entry.repo())) {
            findings.add(Finding.error(path, "\"repo\" is owner/name on GitHub; " + entry.repo() + " is not."));
            return findings;
        }
        for (ApprovedRelease release : entry.releases()) {
            String refusal = pinRefusal(release);
            if (refusal != null) {
                findings.add(Finding.error(path, refusal));
                return findings;
            }
        }
        Change change;
        try {
            change = Change.between(previous, entry);
        } catch (Refused e) {
            findings.add(Finding.error(path, e.getMessage()));
            return findings;
        }
        if (change instanceof Change.Yank yank) {
            String refusal = yankRefusal(yank.why(), Instant.now());
            if (refusal != null) findings.add(Finding.error(path, "yank of " + yank.tag() + ": " + refusal));
        }
        previous.ifPresent(held -> {
            // An admin still pulls or removes a release, and nothing else, of a repository the entry never was.
            if (isAnotherRepository(held, facts)) {
                if (!admin || !(change instanceof Change.Yank || change instanceof Change.Remove)) {
                    findings.add(Finding.error(path, anotherRepository(held)));
                }
            } else if (!admin && !controls(author, held, facts)) {
                findings.add(Finding.error(path, "this entry belongs to whoever controls " + held.repo()
                        + ", and only they may change it: " + author + " did not make its release "
                        + held.newest().tag() + ". Publish under your own entry instead."));
            }
        });
        Optional<ApprovedRelease> approved = change.approves();
        if (approved.isEmpty()) return findings;
        ApprovedRelease release = approved.get();
        String tag = release.tag();
        Optional<EntryFacts.Repo> repo = facts.repo(entry.repo());
        if (repo.isEmpty()) {
            findings.add(Finding.error(path, entry.repo() + " is not a public repository on GitHub."));
            return findings;
        }
        if (change instanceof Change.Create) ids(entry, path, repo.get()).ifPresent(findings::add);
        Optional<EntryFacts.Release> published = facts.release(entry.repo(), tag);
        if (published.isEmpty()) {
            findings.add(Finding.error(path, entry.repo() + " has no GitHub Release " + tag
                    + ". Publish one, then re-run the check."));
            return findings;
        }
        if (published.get().draft() || published.get().prerelease()) {
            findings.add(Finding.error(path, "release " + tag + " is a "
                    + (published.get().draft() ? "draft" : "prerelease") + "; the catalog lists published releases."));
        }
        Optional<String> commit = facts.tagCommit(entry.repo(), tag);
        if (!commit.equals(Optional.of(release.commit()))) {
            findings.add(Finding.error(path, "tag " + tag + " points at " + commit.orElse("nothing") + ", not the"
                    + " pinned commit " + release.commit() + ". Pin the release again (`botmaker plugin publish` or"
                    + " `botmaker bot publish` does)."));
        }
        if (!admin && !controls(author, entry.repo(), tag, facts)) {
            findings.add(Finding.error(path, ACTIONS_BOT.equals(published.get().authorLogin())
                    ? "release " + tag + " was made by a GitHub Action, and " + author + " is not "
                    + repo.get().ownerLogin() + ", so who controls " + entry.repo() + " cannot be told. Make the"
                    + " release from Studio or the CLI, which makes it as you."
                    : "release " + tag + " was made by " + published.get().authorLogin() + ", not " + author
                    + ": the entry is opened by whoever made the release it lists."));
        }
        return findings;
    }

    /**
     * Why a yank's reason or time is not what the rules allow at {@code now}, or {@code null}: a reason of 1 to
     * {@value ApprovedRelease.Yanked#MAX_REASON} characters, a time within a day of the check.
     */
    public static String yankRefusal(ApprovedRelease.Yanked why, Instant now) {
        String reason = why.reason().strip();
        if (reason.isEmpty() || reason.length() > ApprovedRelease.Yanked.MAX_REASON) {
            return "the reason is 1 to " + ApprovedRelease.Yanked.MAX_REASON + " characters; this one is "
                    + reason.length() + ".";
        }
        Instant at;
        try {
            at = Instant.parse(why.at());
        } catch (DateTimeParseException e) {
            return "\"at\" " + why.at() + " is not an ISO-8601 time such as 2026-11-21T10:00:00Z.";
        }
        // Only a time ahead is refused: the checks of a pull request run again days after it was opened, and a yank
        // that passed once must pass again (2026-11-21, the phase's review).
        if (Duration.between(now, at).compareTo(Duration.ofDays(1)) > 0) {
            return "\"at\" " + why.at() + " is more than a day ahead; yank with the time you open the pull request.";
        }
        return null;
    }

    /**
     * Why a release's tag or pins are not what the rules allow, or {@code null}. They reach git and a URL, so the
     * kind's checks match them again.
     */
    static String pinRefusal(ApprovedRelease release) {
        if (!TAG.matcher(release.tag()).matches()) return "\"tag\" " + release.tag() + " is not a release tag.";
        if (!ApprovedRelease.COMMIT.matcher(release.commit()).matches()) {
            return "\"commit\" of " + release.tag() + " is not a full commit hash (40 lower-case hex digits).";
        }
        for (String hash : Stream.of(release.jarSha256(), release.pomSha256(), release.bmkSha256())
                .filter(h -> h != null).toList()) {
            if (!ApprovedRelease.SHA256.matcher(hash).matches()) {
                return "a sha256 of " + release.tag() + " is not 64 lower-case hex digits.";
            }
        }
        return null;
    }

    /**
     * What a new entry's ids are refused or warned for: they are {@code repo}'s, and one without them, which a botmaker
     * from before 2026-12-25 writes, is only warned about until every entry has them.
     */
    private static Optional<Finding> ids(Entry entry, String path, EntryFacts.Repo repo) {
        if (entry.repositoryId() == 0) {
            return Optional.of(Finding.warning(path, "the entry carries no \"repositoryId\" and \"ownerId\"; the"
                    + " newest botmaker writes them."));
        }
        if (entry.repositoryId() == repo.id() && entry.ownerId() == repo.ownerId()) return Optional.empty();
        return Optional.of(Finding.error(path, "\"repositoryId\" and \"ownerId\" are GitHub's numbers for "
                + entry.repo() + ", " + repo.id() + " and " + repo.ownerId() + "; this entry says "
                + entry.repositoryId() + " and " + entry.ownerId() + "."));
    }

    /**
     * Whether GitHub now holds, at {@code held}'s name, another repository than the one listed (2026-12-25). One gone
     * or private is not: nobody holds the name then, and {@link #controls(String, Entry, EntryFacts)} says no.
     */
    public static boolean isAnotherRepository(Entry held, EntryFacts facts) {
        return held.repositoryId() != 0 && facts.repo(held.repo()).filter(r -> !held.isListed(r)).isPresent();
    }

    /** What is said of an entry that {@link #isAnotherRepository}. */
    public static String anotherRepository(Entry held) {
        return "GitHub has another repository at " + held.repo() + " now than the one the catalog lists"
                + " (repository id " + held.repositoryId() + "). Only an admin may change its entry, to yank or remove.";
    }

    /** Whether {@code author} controls {@code held}: rule 3 on its newest release, at the repository it lists. */
    public static boolean controls(String author, Entry held, EntryFacts facts) {
        if (held.repositoryId() != 0 && facts.repo(held.repo()).filter(held::isListed).isEmpty()) return false;
        return controls(author, held.repo(), held.newest().tag(), facts);
    }

    /**
     * Rule 3: {@code author} made the release at {@code tag}, or the release was made by an Action (or is gone)
     * and {@code author} is the repository's current owner. GitHub logins ignore case.
     */
    private static boolean controls(String author, String repo, String tag, EntryFacts facts) {
        // An Action opening the pull request proves nothing about who controls a repository.
        if (author == null || author.isBlank() || same(author, ACTIONS_BOT)) return false;
        Optional<EntryFacts.Release> release = facts.release(repo, tag);
        if (release.isPresent() && same(author, release.get().authorLogin())) return true;
        if (release.isPresent() && !ACTIONS_BOT.equals(release.get().authorLogin())) return false;
        return facts.repo(repo).map(r -> same(author, r.ownerLogin())).orElse(false);
    }

    /**
     * A removal, only by whoever controls the entry. Not even when its repository answers 404: a repository made
     * private for a while answers that too, and removing its entry would unlist it for no one's asking.
     * The catalog leaves a gone repository out anyway; the admin removes its file by hand.
     */
    private static List<Finding> removal(String path, Entry held, String author, EntryFacts facts) {
        if (isAnotherRepository(held, facts)) return List.of(Finding.error(path, anotherRepository(held)));
        if (controls(author, held, facts)) return List.of();
        return List.of(Finding.error(path, "only whoever controls " + held.repo() + " may remove this entry."));
    }

    /**
     * Whether {@code authorId} is an admin in the base tree's {@code publishers.json}. One that does not read
     * makes nobody an admin: the exception is lost, never granted.
     */
    private static boolean isAdmin(Path base, long authorId) {
        try {
            return Publishers.read(base.resolve(Publishers.FILE)).isAdmin(authorId);
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    /** What {@link Part#KIND} needs before it reads the entry, when rule 1 ran in another step. */
    private static List<Finding> oneEntry(Request request) {
        if (isMoveShape(request)) return List.of();
        if (request.changed().size() == 1 && (EntryPath.parse(request.changed().getFirst()).isPresent()
                || isPublishers(request) || isAdvisory(request))) {
            return List.of();
        }
        return List.of(Finding.error(String.join(", ", request.changed()), "the kind's checks read exactly one"
                + " entry path; run the rules first."));
    }

    /**
     * The bot or plugin checks for the one release a passing pull request approves; a removal or a detach has
     * none. The pins are matched again here, since they reach git and a URL and {@link Part#KIND} runs without
     * rules 2–5.
     */
    private static List<Finding> kindChecks(Request request, EntryFacts facts, Console console) {
        // A move approves no release; the rules decided it.
        if (isPublishers(request) || isAdvisory(request) || isMoveShape(request)) return List.of();
        String path = request.changed().getFirst();
        Path file = request.head().resolve(path);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return List.of();
        if (request.base().isEmpty()) {
            return List.of(Finding.error(path, "the kind's checks ran without --base, so which release this pull"
                    + " request approves cannot be told."));
        }
        try {
            EntryPath named = EntryPath.parse(path).orElseThrow();
            Entry entry = read(file, named.kind());
            Optional<ApprovedRelease> approved = Change.between(readIfPresent(request.base().get(), named), entry)
                    .approves();
            if (approved.isEmpty()) return List.of();
            ApprovedRelease release = approved.get();
            if (!Entry.isSlug(entry.repo()) || pinRefusal(release) != null) {
                return List.of(Finding.error(path, "\"repo\" or the release's pins are not what the rules allow;"
                        + " run the rules first."));
            }
            Optional<Catalog> catalog = Catalog.read(request.head().resolve(Catalog.FILE));
            Mvn mvn = new Mvn(console);
            try (Subjects subjects = new Subjects(console, mvn)) {
                return switch (entry) {
                    case BotEntry bot -> BotChecks.checkRelease(bot.repo(), release, path, pluginRepos(catalog),
                            catalog, facts, mvn);
                    case PluginEntry plugin -> PluginChecks.check(plugin, release, path, facts, subjects);
                };
            }
        } catch (Refused e) {
            return List.of(Finding.error(path, e.getMessage()));
        } catch (IOException | IllegalArgumentException e) {
            return List.of(Finding.error(path, "could not run the checks: " + e.getMessage()));
        } catch (UncheckedIOException e) {
            return List.of(Finding.error(path, "could not reach GitHub: " + e.getCause().getMessage()
                    + ". Re-run the check."));
        }
    }

    /** The catalog's plugins' {@code owner/repo} by coordinate key ({@link PomFacts#key}). */
    public static Map<String, String> pluginRepos(Optional<Catalog> catalog) {
        return catalog.map(c -> c.plugins().stream().collect(Collectors.toMap(
                p -> p.coordinate().toLowerCase(Locale.ROOT), Catalog.Plugin::repo, (a, b) -> a))).orElse(Map.of());
    }

    /** Another entry file in {@code root} whose name equals {@code named}'s ignoring case only. */
    private static Optional<String> caseTwin(Path root, EntryPath named) {
        String directory = named.kind() == EntryPath.Kind.BOT ? EntryPath.BOTS : EntryPath.PLUGINS;
        String name = named.path().substring(directory.length());
        Path dir = root.resolve(directory);
        if (!Files.isDirectory(dir)) return Optional.empty();
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString())
                    .filter(other -> other.equalsIgnoreCase(name) && !other.equals(name))
                    .map(other -> directory + other).findFirst();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Optional<Entry> readIfPresent(Path root, EntryPath named) throws IOException {
        Path file = root.resolve(named.path());
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        return Optional.of(read(file, named.kind()));
    }

    private static Entry read(Path file, EntryPath.Kind kind) throws IOException {
        return kind == EntryPath.Kind.BOT ? BotEntry.read(file) : PluginEntry.read(file);
    }

    /** A pull request that changes {@code publishers.json} alone: no entry, so no kind's check. */
    private static boolean isPublishers(Request request) {
        return request.changed().equals(List.of(Publishers.FILE));
    }

    /** A pull request that changes one advisory alone: no entry, so no kind's check. */
    private static boolean isAdvisory(Request request) {
        return request.changed().size() == 1 && Advisory.idOf(request.changed().getFirst()).isPresent();
    }

    /** An account id as GitHub prints it, or {@code -1}, which the usage check refuses. */
    private static long accountId(String text) {
        try {
            long id = Long.parseLong(text.trim());
            return id < 0 ? -1 : id;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
    }

    /** Lines as written: a trailing space is part of a file name, and trimming it would check another file. */
    private static List<String> changedPaths(List<String> args) throws IOException {
        if (args.size() == 1 && args.getFirst().startsWith("@")) {
            return Files.readAllLines(Path.of(args.getFirst().substring(1))).stream()
                    .filter(line -> !line.isEmpty()).toList();
        }
        return args;
    }
}
