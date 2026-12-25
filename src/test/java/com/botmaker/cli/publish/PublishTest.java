// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.publish;

import com.botmaker.cli.catalog.ApprovedRelease;
import com.botmaker.cli.catalog.BotEntry;
import com.botmaker.cli.catalog.Catalog;
import com.botmaker.cli.catalog.Entry;
import com.botmaker.cli.catalog.EntryGate;
import com.botmaker.cli.catalog.EntryPath;
import com.botmaker.cli.catalog.FakeFacts;
import com.botmaker.cli.catalog.Platform;
import com.botmaker.cli.catalog.PluginEntry;
import com.botmaker.cli.catalog.Publishers;
import com.botmaker.cli.catalog.Rank;
import com.botmaker.cli.validate.CheckResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link Publish}'s steps in order, over a real git folder, a pretend GitHub and a pretend JitPack. */
class PublishTest {

    private static final String REPO = "somedev/thing";
    private static final String PLUGIN = "plugins/somedev__thing.json";
    private static final String ORIGIN = "https://github.com/somedev/thing.git";

    @TempDir
    Path dir;

    private final FakeFacts facts = new FakeFacts().repo(REPO, 2, "", null);
    private final FakeRunner runner = new FakeRunner(facts);
    private final Map<String, Entry> listed = new HashMap<>();
    private final List<String> checked = new ArrayList<>();
    private Checks.Result folderResult = Checks.Result.passed();
    private Optional<String> jitpackFailure = Optional.empty();

    private final Checks checks = new Checks() {
        @Override
        public Result folder(PublishTarget target, Listener listener) {
            checked.add("folder after " + runner.commands());
            return folderResult;
        }

        @Override
        public Result published(String coordinate, Listener listener) {
            checked.add("jar " + coordinate);
            return Result.passed();
        }
    };

    private final CatalogPr.Reader catalog = new CatalogPr.Reader() {
        @Override
        public Optional<Entry> listed(EntryPath path) {
            return Optional.ofNullable(listed.get(path.path()));
        }

        @Override
        public Optional<Catalog> catalog() {
            return index;
        }

        @Override
        public Optional<Publishers> publishers() {
            return publishers;
        }
    };
    private Optional<Catalog> index = Optional.empty();
    private Optional<Publishers> publishers = Optional.empty();

    private final Jitpack.Probe jitpack = new Jitpack.Probe() {
        @Override
        public boolean built(String pomUrl) {
            facts.jitpack.add("com.github.somedev:thing:" + pomUrl.split("/")[7]);
            return true;
        }

        @Override
        public Optional<String> failure(String buildUrl) {
            return jitpackFailure;
        }
    };

    private Publish.Outcome publish(EntryPath.Kind kind, Optional<String> tag, boolean dryRun) {
        return new Publish(facts, catalog, checks, jitpack, duration -> true).run(new PublishRequest(dir, kind,
                Level.PATCH, tag, Optional.empty(), dryRun, "botmaker plugin publish"), FakeRunner.QUIET, runner.host(dir));
    }

    private Publish.Outcome publish() {
        return publish(EntryPath.Kind.PLUGIN, Optional.empty(), false);
    }

    @Test
    void a_plugin_is_checked_then_tagged_released_built_and_listed() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        Publish.Outcome outcome = publish();

        Publish.Outcome.Opened opened = assertInstanceOf(Publish.Outcome.Opened.class, outcome, outcome.toString());
        assertEquals(Optional.of(FakeRunner.PR_URL), opened.pullRequest());
        ApprovedRelease release = opened.entry().newest();
        assertEquals("v0.1.0", release.tag());
        assertEquals(FakeFacts.commitOf("v0.1.0"), release.commit());
        assertEquals(new PluginEntry(REPO, List.of(release)).identified(facts.repo(REPO).orElseThrow()),
                opened.entry(), "a new entry carries GitHub's ids");
        assertTrue(opened.entry().repositoryId() > 0);

        assertEquals("folder after []", checked.getFirst(), "the folder is checked before anything changes");
        assertEquals("jar com.github.somedev:thing:v0.1.0", checked.get(1));
        List<String> commands = runner.commands();
        String files = String.join(" ", JitpackFiles.PATHS);
        assertEquals(List.of("git add -- " + files,
                "git commit -qm Build on JitPack with BotMaker's build script -- " + files,
                "git push origin HEAD", "git tag v0.1.0", "git push origin refs/tags/v0.1.0",
                "gh release create v0.1.0 --repo somedev/thing --title v0.1.0 --notes somedev/thing v0.1.0."
                        + " --verify-tag"), commands.subList(0, 6));
        assertTrue(commands.getLast().startsWith("gh pr create --repo BotMakerDev/botmaker-catalog"), commands.getLast());
        assertEquals(Map.of(), JitpackFiles.stale(dir), "the tag carries this botmaker's JitPack build");
        assertEquals("", runner.read(dir, List.of("git", "status", "--porcelain")).orElseThrow());
    }

    /** A folder whose JitPack build is this jar's commits nothing before the tag. */
    @Test
    void current_jitpack_files_are_not_committed_again() throws Exception {
        JitpackFiles.write(dir, JitpackFiles.bundled());
        FakeRunner.repository(dir, ORIGIN);
        assertInstanceOf(Publish.Outcome.Opened.class, publish());
        assertEquals("git push origin HEAD", runner.commands().getFirst());
    }

    @Test
    void a_saved_state_is_refused_before_anything_is_pushed() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        FakeRunner.git(dir, "checkout", "-qb", "botmaker/saved/2026-10-30-1200");
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(refused.reason().contains("saved state"), refused.reason());
        assertTrue(runner.commands().stream().noneMatch(c -> c.startsWith("git push")), runner.commands().toString());
    }

    /** JitPack serves no -SNAPSHOT, so a tag on one would build Error for good. */
    @Test
    void a_snapshot_parent_is_refused_before_anything_is_tagged() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        Files.writeString(dir.resolve("pom.xml"), "<project><parent><groupId>com.github.BotMakerDev</groupId>"
                + "<artifactId>botmaker-plugin-parent</artifactId><version>0.1.0-SNAPSHOT</version></parent>"
                + "<artifactId>thing</artifactId></project>\n");
        FakeRunner.git(dir, "commit", "-qam", "snapshot parent");
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(refused.reason().contains("JitPack never serves") && refused.reason().contains("plugin upgrade"),
                refused.reason());
        assertEquals(List.of(), runner.changes);
    }

    @Test
    void a_dry_run_names_the_jitpack_files_and_writes_none() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        List<String> steps = new ArrayList<>();
        Listener listener = new Listener() {
            @Override
            public void step(String line) {
                steps.add(line);
            }

            @Override
            public void warn(String line) {
            }

            @Override
            public void checks(List<CheckResult> results) {
            }
        };
        new Publish(facts, catalog, checks, jitpack, duration -> true).run(new PublishRequest(dir,
                EntryPath.Kind.PLUGIN, Level.PATCH, Optional.empty(), Optional.empty(), true, "botmaker plugin publish"),
                listener, runner.host(dir));
        assertTrue(steps.stream().anyMatch(s -> s.startsWith("Would write and commit jitpack.yml")), steps.toString());
        assertFalse(Files.exists(dir.resolve("jitpack.yml")));
    }

    @Test
    void a_local_check_that_fails_tags_nothing() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        folderResult = Checks.Result.refused("the plugin does not pass its own checks (above).");
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(refused.reason().contains("Nothing was tagged"), refused.reason());
        assertEquals(List.of(), runner.changes);
    }

    @Test
    void a_dirty_tree_is_refused_before_the_check() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        Files.writeString(dir.resolve("pom.xml"), "<project>changed</project>\n");
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(refused.reason().contains("uncommitted changes"), refused.reason());
        assertEquals(List.of(), checked);
        assertEquals(List.of(), runner.changes);
    }

    /** Review focus 4: the build log named, no pull request opened. */
    @Test
    void a_jitpack_error_stops_with_the_build_log_and_opens_nothing() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        jitpackFailure = Optional.of("No build artifacts found. See the log: com/github/somedev/thing/v0.1.0/build.log");
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(refused.reason().contains("https://jitpack.io/com/github/somedev/thing/v0.1.0/build.log"),
                refused.reason());
        assertTrue(runner.commands().stream().noneMatch(c -> c.startsWith("gh repo clone") || c.startsWith("gh pr")),
                runner.commands().toString());
        assertEquals(1, checked.size(), "the jar is not checked");
    }

    @Test
    void a_dry_run_checks_and_changes_nothing() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        Publish.Outcome outcome = publish(EntryPath.Kind.PLUGIN, Optional.empty(), true);
        assertEquals(new Publish.Outcome.WouldList(REPO, "v0.1.0", NextVersion.Listing.NEW), outcome);
        assertEquals(1, checked.size());
        assertEquals(List.of(), runner.changes);
    }

    /** Review focus 2, end to end: the second run makes no tag and no release, and opens the pull request. */
    @Test
    void a_rerun_after_the_release_lists_that_tag_without_tagging_again() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        FakeRunner.git(dir, "tag", "v0.1.0");
        facts.release(REPO, "v0.1.0", "somedev");

        Publish.Outcome.Opened opened = assertInstanceOf(Publish.Outcome.Opened.class, publish());
        assertEquals("v0.1.0", opened.tag());
        assertTrue(runner.commands().stream().noneMatch(c -> c.startsWith("git tag") || c.startsWith("gh release")
                || c.startsWith("git push origin")), runner.commands().toString());
        assertEquals(List.of("jar com.github.somedev:thing:v0.1.0"), checked, "EXISTING: the folder is not checked");
    }

    @Test
    void a_release_the_catalog_lists_already_does_nothing() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        FakeRunner.git(dir, "tag", "v0.1.0");
        facts.release(REPO, "v0.1.0", "somedev");
        listed.put(PLUGIN, new PluginEntry(REPO, List.of(FakeFacts.pluginRelease("v0.1.0"))));
        Publish.Outcome outcome = publish(EntryPath.Kind.PLUGIN, Optional.of("v0.1.0"), false);
        // The plugin's path is learnt from the jar for an EXISTING release, then the listed tag is seen.
        assertEquals(new Publish.Outcome.AlreadyListed(REPO, "v0.1.0"), outcome);
        assertFalse(runner.commands().stream().anyMatch(c -> c.startsWith("gh pr")), runner.commands().toString());
    }

    @Test
    void someone_elses_entry_is_refused_before_anything_is_tagged() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        facts.release(REPO, "v0.0.9", "otherdev");
        listed.put(PLUGIN, new PluginEntry(REPO, List.of(FakeFacts.pluginRelease("v0.0.9"))));
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(refused.reason().contains("belongs to whoever controls"), refused.reason());
        assertEquals(List.of(), runner.changes);
    }

    /** The catalog's two rules on whose name it is, met before anything is tagged. */
    @Test
    void aNameThatIsAnotherListingsIsRefusedBeforeAnythingIsTagged() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        facts.release(REPO, "v0.0.9", "somedev");
        listed.put(PLUGIN, new PluginEntry(REPO, List.of(FakeFacts.pluginRelease("v0.0.9")), List.of(), 777, 2));
        Publish.Outcome.Refused another = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(another.reason().contains("another repository"), another.reason());

        listed.clear();
        listed.put(EntryPath.bot(REPO), new BotEntry(REPO, List.of(FakeFacts.botRelease("v0.0.9")), false, List.of(), 777, 2));
        Publish.Outcome.Refused otherKind = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(otherKind.reason().contains("another repository"), otherKind.reason());

        listed.clear();
        index = Optional.of(new Catalog(Catalog.SCHEMA_VERSION, "2026-12-25T00:00:00Z",List.of(new Catalog.Plugin(
                "newdev/thing2", Rank.COMMUNITY, "com.github.newdev:thing2", "Thing", "", List.of(), 0, List.of(),
                null, List.of())), List.of(new Catalog.Bot("newdev/thing2", Rank.COMMUNITY, "", List.of(), 0, null,
                List.of(), null, null, List.of("SomeDev/Thing")))));
        Publish.Outcome.Refused former = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(former.reason().contains("formerly"), former.reason());
        assertEquals(List.of(), runner.changes);

        publishers = Optional.of(new Publishers(List.of(new Publishers.Publisher(runner.accountId, "somedev")),
                List.of()));
        assertInstanceOf(Publish.Outcome.Opened.class, publish(), "an admin decides");
    }

    @Test
    void a_plugin_with_no_origin_is_refused() throws Exception {
        FakeRunner.repository(dir, null);
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertTrue(refused.reason().contains("Push the plugin to GitHub first"), refused.reason());
    }

    @Test
    void a_bot_with_no_origin_gets_its_repository_created_named_after_the_folder() throws Exception {
        Path bot = Files.createDirectories(dir.resolve("farmbot"));
        dir = FakeRunner.repository(bot, null);
        facts.repo("somedev/farmbot", 2, "", null);  // what GitHub shows once `gh repo create` made it
        Publish.Outcome.Opened opened = assertInstanceOf(Publish.Outcome.Opened.class,
                publish(EntryPath.Kind.BOT, Optional.empty(), false));
        // the pom has no <name>: the file is named after the repository, not the artifactId
        String bmk = facts.assets.get("somedev/farmbot@v0.1.0/farmbot-0.1.0.bmk");
        assertEquals(new BotEntry("somedev/farmbot", List.of(ApprovedRelease.ofBot("v0.1.0",
                FakeFacts.commitOf("v0.1.0"), bmk)), false)
                .identified(facts.repo("somedev/farmbot").orElseThrow()), opened.entry());
        // the JitPack build is committed first, and the new repository is pushed with it
        List<String> commands = runner.commands();
        assertEquals("git add -- " + String.join(" ", JitpackFiles.PATHS), commands.getFirst());
        assertEquals("gh repo create somedev/farmbot --source . --push --public", commands.get(2));
    }

    /** A bot's release step writes its .bmk from the tagged HEAD, attaches it, and pins what it attached. */
    @Test
    void aBotReleaseUploadsItsBmk() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        Publish.Outcome.Opened opened = assertInstanceOf(Publish.Outcome.Opened.class,
                publish(EntryPath.Kind.BOT, Optional.empty(), false));
        List<String> commands = runner.commands();
        int release = commands.indexOf("gh release create v0.1.0 --repo somedev/thing --title v0.1.0 --notes"
                + " somedev/thing v0.1.0. --verify-tag");
        String upload = commands.get(release + 1);
        assertTrue(upload.startsWith("gh release upload v0.1.0 ") && upload.endsWith("thing-0.1.0.bmk --repo"
                + " somedev/thing --clobber"), upload);
        String sha = facts.assets.get(REPO + "@v0.1.0/thing-0.1.0.bmk");
        assertTrue(sha != null && sha.matches("[0-9a-f]{64}"), String.valueOf(sha));
        assertEquals(sha, opened.entry().newest().bmkSha256());
        assertFalse(Files.exists(Path.of(upload.split(" ")[4])), "the written file is not left behind");
        // a bot another bot calls is resolved from JitPack, which builds it only with BotMaker's build script
        assertEquals(Map.of(), JitpackFiles.stale(dir), "the tag carries this botmaker's JitPack build");
        assertTrue(commands.indexOf("git commit -qm Build on JitPack with BotMaker's build script -- "
                + String.join(" ", JitpackFiles.PATHS)) < commands.indexOf("git tag v0.1.0"), commands.toString());

        // a folder past the tag lists the release without one
        facts.assets.clear();
        listed.clear();
        FakeRunner.commit(dir, "later");
        opened = assertInstanceOf(Publish.Outcome.Opened.class,
                publish(EntryPath.Kind.BOT, Optional.of("v0.1.0"), false));
        assertEquals(null, opened.entry().newest().bmkSha256());
        assertEquals(Map.of(), facts.assets);
    }

    @Test
    void a_bot_folder_named_like_someone_elses_existing_repository_is_refused() throws Exception {
        Path bot = Files.createDirectories(dir.resolve("farmbot"));
        dir = FakeRunner.repository(bot, null);
        runner.existingRepos.add("somedev/farmbot");
        Publish.Outcome.Refused refused = assertInstanceOf(Publish.Outcome.Refused.class,
                publish(EntryPath.Kind.BOT, Optional.empty(), false));
        assertTrue(refused.reason().contains("already exists"), refused.reason());
        assertEquals(List.of(), runner.changes);
    }

    @Test
    void a_dry_run_already_refuses_a_repository_name_someone_holds() throws Exception {
        Path bot = Files.createDirectories(dir.resolve("farmbot"));
        dir = FakeRunner.repository(bot, null);
        runner.existingRepos.add("somedev/farmbot");
        assertInstanceOf(Publish.Outcome.Refused.class, publish(EntryPath.Kind.BOT, Optional.empty(), true));
        assertEquals(List.of(), checked, "refused before the check");
    }

    /** The repository is public and the check just built target/: the first commit leaves the build out. */
    @Test
    void a_bot_folder_that_is_no_repository_is_committed_without_its_build() throws Exception {
        Path bot = Files.createDirectories(dir.resolve("farmbot"));
        FakeRunner.botFiles(bot);
        Files.createDirectories(bot.resolve("target/classes"));
        Files.writeString(bot.resolve("target/classes/Main.class"), "built");
        dir = bot;
        facts.repo("somedev/farmbot", 2, "", null);
        assertInstanceOf(Publish.Outcome.Opened.class, publish(EntryPath.Kind.BOT, Optional.empty(), false));
        assertEquals("target/\n", Files.readString(bot.resolve(".gitignore")));
        FakeRunner.git(bot, "ls-files", "--error-unmatch", ".gitignore");
        assertThrows(IOException.class, () -> FakeRunner.git(bot, "ls-files", "--error-unmatch",
                "target/classes/Main.class"));
        assertEquals("git init -q -b main", runner.commands().getFirst());
    }

    @Test
    void a_failed_push_stops_before_the_tag() throws Exception {
        JitpackFiles.write(dir, JitpackFiles.bundled());
        FakeRunner.repository(dir, ORIGIN);
        runner.failing.add(List.of("git", "push", "origin", "HEAD"));
        assertInstanceOf(Publish.Outcome.Refused.class, publish());
        assertEquals(List.of("git push origin HEAD"), runner.commands());
    }

    /** An admin (by account id) lists an entry whose release no one person made: rule 4's exception, as the catalog's. */
    @Test
    void an_admin_lists_a_release_the_actions_bot_made() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        runner.login = "maintainer";
        facts.release(REPO, "v0.0.9", EntryGate.ACTIONS_BOT).release(REPO, "v0.1.0", EntryGate.ACTIONS_BOT);
        listed.put(PLUGIN, new PluginEntry(REPO, List.of(FakeFacts.pluginRelease("v0.0.9"))));
        Publish.Outcome refused = publish(EntryPath.Kind.PLUGIN, Optional.of("v0.1.0"), false);
        assertInstanceOf(Publish.Outcome.Refused.class, refused, "not an admin: " + refused);

        publishers = Optional.of(new Publishers(List.of(new Publishers.Publisher(runner.accountId, "maintainer")),
                List.of()));
        Publish.Outcome outcome = publish(EntryPath.Kind.PLUGIN, Optional.of("v0.1.0"), false);
        assertInstanceOf(Publish.Outcome.Opened.class, outcome, outcome.toString());
    }

    @Test
    void checks_left_to_the_catalog_never_publish_a_new_version() throws Exception {
        FakeRunner.repository(dir, ORIGIN);
        Publish.Outcome outcome = new Publish(facts, catalog, Checks.LEFT_TO_THE_CATALOG, jitpack, duration -> true)
                .run(new PublishRequest(dir, EntryPath.Kind.PLUGIN, Level.PATCH, Optional.empty(), Optional.empty(),
                        false, "test"), FakeRunner.QUIET, runner.host(dir));
        assertInstanceOf(Publish.Outcome.Refused.class, outcome);
        assertEquals(List.of(), runner.changes);
    }

    @Test
    void platformsWrittenToPom() throws Exception {
        Path pom = Files.writeString(dir.resolve("pom.xml"), """
                <project><modelVersion>4.0.0</modelVersion><groupId>g</groupId><artifactId>a</artifactId>\
                <version>1</version></project>""");
        String written = Publish.platformsPom(dir, List.of(Platform.WINDOWS)).orElseThrow();
        assertTrue(written.contains("<botmaker.platforms>windows</botmaker.platforms>"), written);
        assertEquals(Optional.empty(), Publish.platformsPom(dir, List.of()), "none asked: the pom stays");
        assertEquals(Optional.empty(), Publish.platformsPom(dir, Platform.known()), "all, and the pom names none");
        Files.writeString(pom, written);
        assertEquals(Optional.empty(), Publish.platformsPom(dir, List.of(Platform.WINDOWS)), "already so");
        assertTrue(Publish.platformsPom(dir, List.of(Platform.MACOS, Platform.LINUX)).orElseThrow()
                .contains("<botmaker.platforms>linux,macos</botmaker.platforms>"));
        Files.writeString(pom, written.replace(">windows<", ">windows,beos<"));
        assertTrue(Publish.platformsPom(dir, List.of(Platform.WINDOWS)).orElseThrow()
                .contains("<botmaker.platforms>windows</botmaker.platforms>"), "an unknown id is written away");
    }
}
