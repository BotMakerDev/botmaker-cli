// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static com.botmaker.cli.catalog.FakeFacts.botJson;
import static com.botmaker.cli.catalog.FakeFacts.botRelease;
import static com.botmaker.cli.catalog.FakeFacts.commitOf;
import static com.botmaker.cli.catalog.FakeFacts.json;
import static com.botmaker.cli.catalog.FakeFacts.pluginJson;
import static com.botmaker.cli.catalog.FakeFacts.pluginRelease;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntryGateTest {

    private static final String SDK = "plugins/BotMakerDev__botmaker-sdk.json";
    private static final String SDK_REPO = "BotMakerDev/botmaker-sdk";
    private static final String BOT = "bots/somedev__firestone.json";
    private static final long ADMIN_ID = 330995542;

    @TempDir
    Path head;
    @TempDir
    Path base;

    private final FakeFacts facts = new FakeFacts();

    @BeforeEach
    void catalog() throws IOException {
        write(base, SDK, pluginJson(SDK_REPO, "v2.1.0"));
        write(head, SDK, pluginJson(SDK_REPO, "v2.1.0"));
        facts.repo(SDK_REPO, 1, "The SDK.", null)
                .release(SDK_REPO, "v2.1.0", "LiQiyeDev")
                .repo("somedev/firestone", 2, "Idle runs.", null)
                .release("somedev/firestone", "v1.2.0", "somedev")
                .repo("mallory/sdk", 9, "", null)
                .release("mallory/sdk", "v1", "mallory");
    }

    @Test
    void a_new_bot_by_the_releases_author_passes() throws IOException {
        write(head, BOT, json(newBot("somedev/firestone", "v1.2.0")));
        assertEquals(List.of(), check("somedev", BOT));
        assertEquals(List.of(), check("SomeDev", BOT), "GitHub logins ignore case");
    }

    @Test
    void aNewEntryHoldsItsRepositorysIds() throws IOException {
        BotEntry bot = newBot("somedev/firestone", "v1.2.0");
        write(head, BOT, json(new BotEntry(bot.repo(), bot.releases(), false, List.of(), 777, bot.ownerId())));
        assertRefused(check("somedev", BOT), "\"repositoryId\" and \"ownerId\"");
        write(head, BOT, json(new BotEntry(bot.repo(), bot.releases(), false, List.of(), bot.repositoryId(), 777)));
        assertRefused(check("somedev", BOT), "\"repositoryId\" and \"ownerId\"");

        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        List<Finding> without = check("somedev", BOT);
        assertEquals(List.of(Finding.Severity.WARNING), without.stream().map(Finding::severity).toList(),
                "only warned about: " + without);
        write(head, BOT, json(bot).replaceFirst("\"ownerId\" : 2,", ""));
        assertRefused(check("somedev", BOT), "not an entry of this schema");
    }

    @Test
    void theIdsNeverChangeAfterwards() throws IOException {
        facts.release("somedev/firestone", "v1.3.0", "somedev");
        BotEntry bot = newBot("somedev/firestone", "v1.2.0");
        write(base, BOT, json(bot));
        write(head, BOT, botJson("somedev/firestone", "v1.2.0", "v1.3.0"));
        assertRefused(check("somedev", BOT), "keeps its \"repositoryId\"");
        write(head, BOT, json(bot.appended(botRelease("v1.3.0"))));
        assertEquals(List.of(), check("somedev", BOT));
    }

    @Test
    void anEntryChangesOnlyWhileItsNameIsTheRepositoryItLists() throws IOException {
        admins();
        BotEntry bot = newBot("somedev/firestone", "v1.2.0");
        write(base, BOT, json(bot));
        facts.repoWithId("somedev/firestone", "somedev/firestone", 777)
                .release("somedev/firestone", "v1.3.0", "somedev");

        write(head, BOT, json(bot.appended(botRelease("v1.3.0"))));
        assertRefused(check("somedev", BOT), "another repository");
        assertRefused(check("BotMakerDev", ADMIN_ID, BOT), "another repository");
        write(head, BOT, json(bot.withReleases(List.of(botRelease("v1.2.0").yank(
                new ApprovedRelease.Yanked("Broken.", Instant.now().toString()))))));
        assertRefused(check("somedev", BOT), "another repository");
        assertEquals(List.of(), check("BotMakerDev", ADMIN_ID, BOT), "an admin still pulls a release");
        write(head, BOT, json(bot.withDetached(true)));
        assertRefused(check("BotMakerDev", ADMIN_ID, BOT), "another repository");
        BotEntry yanked = bot.withReleases(List.of(botRelease("v1.2.0").yank(
                new ApprovedRelease.Yanked("Broken.", Instant.now().toString()))));
        write(base, BOT, json(yanked));
        write(head, BOT, json(bot));
        assertRefused(check("BotMakerDev", ADMIN_ID, BOT), "another repository");
        write(base, BOT, json(bot));
        Files.delete(head.resolve(BOT));
        assertRefused(check("somedev", BOT), "another repository");
        assertEquals(List.of(), check("BotMakerDev", ADMIN_ID, BOT), "an admin still removes the entry");
    }

    @Test
    void aNewEntryTakesNoNameAnotherEntryHadFormerly() throws IOException {
        admins();
        write(base, MOVED, json(new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0")), false)
                .moved("newdev/firestone2", 0)));
        String upper = "bots/SomeDev__Firestone.json";
        facts.repo("SomeDev/Firestone", 5, "", null).release("SomeDev/Firestone", "v1", "SomeDev");
        write(head, upper, json(newBot("SomeDev/Firestone", "v1")));
        assertRefused(check("SomeDev", upper), "formerly SomeDev/Firestone");
        assertEquals(List.of(), check("BotMakerDev", ADMIN_ID, upper), "an admin decides");
    }

    /** A bot at the name of a listed plugin whose repository is another one now, and the same by a move. */
    @Test
    void anEntryTakesNoNameTheCatalogListsForAnotherRepository() throws IOException {
        admins();
        String plugin = "plugins/somedev__firestone.json";
        write(base, plugin, json(new PluginEntry("somedev/firestone", List.of(FakeFacts.pluginRelease("v1")),
                List.of(), 777, 7)));
        write(head, plugin, Files.readString(base.resolve(plugin)));
        write(head, BOT, json(newBot("somedev/firestone", "v1.2.0")));
        assertRefused(check("somedev", BOT), "another repository");
        assertEquals(List.of(), check("BotMakerDev", ADMIN_ID, BOT), "an admin decides");

        BotEntry held = renamedOnGitHub();
        Files.delete(base.resolve(plugin));
        write(base, "plugins/newdev__firestone2.json", json(new PluginEntry("newdev/firestone2",
                List.of(FakeFacts.pluginRelease("v1")), List.of(), 777, 7)));
        write(head, MOVED, json(held.moved("newdev/firestone2", 2)));
        assertRefused(check("newdev", BOT, MOVED), "another repository");
    }

    @Test
    void aMoveTakesNoNameAnotherEntryHadFormerly() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        BotEntry held = renamedOnGitHub();
        write(base, "bots/third__other.json", json(new BotEntry("newdev/firestone2",
                List.of(botRelease("v1")), false).moved("third/other", 0)));
        write(head, MOVED, json(held.moved("newdev/firestone2", 2)));
        assertRefused(check("newdev", BOT, MOVED), "formerly newdev/firestone2");
    }

    @Test
    void aMoveKeepsTheRepositorysIdAndTakesTheNewOwners() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        renamedOnGitHub();
        facts.repo("somedev/firestone", 8, "newdev/firestone2", "", null)
                .repo("newdev/firestone2", 8, "newdev/firestone2", "", null);
        long id = facts.repo("newdev/firestone2").orElseThrow().id();
        BotEntry held = new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0")), false, List.of(), id, 2);
        write(base, BOT, json(held));
        write(head, MOVED, json(held.moved("newdev/firestone2", 8)));
        assertEquals(List.of(), check("newdev", BOT, MOVED));
        write(head, MOVED, json(held.moved("newdev/firestone2", 2)));
        assertRefused(check("newdev", BOT, MOVED), "\"ownerId\"");
        write(head, MOVED, json(new BotEntry("somedev/firestone", held.releases(), false)
                .moved("newdev/firestone2", 8)));
        assertRefused(check("newdev", BOT, MOVED), "a move changes only");

        BotEntry another = new BotEntry("somedev/firestone", held.releases(), false, List.of(), 777, 2);
        write(base, BOT, json(another));
        write(head, MOVED, json(another.moved("newdev/firestone2", 8)));
        assertRefused(check("newdev", BOT, MOVED), "another repository");
    }

    @Test
    void two_paths_or_a_path_that_is_no_entry_are_refused() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        assertRefused(check("somedev", BOT, "README.md"), "exactly one");
        assertRefused(check("somedev", ".github/workflows/index.yml"), "not an entry path");
        assertRefused(check("somedev", "catalog.json"), "not an entry path");
    }

    @Test
    void a_file_whose_name_is_not_its_content_is_refused() throws IOException {
        write(head, "bots/somedev__other.json", botJson("somedev/firestone", "v1.2.0"));
        assertRefused(check("somedev", "bots/somedev__other.json"), "rename it to " + BOT);
    }

    @Test
    void a_field_outside_the_schema_or_a_tag_twice_is_refused() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0").replaceFirst("}\\s*$", ", \"rank\": \"admin\" }"));
        assertRefused(check("somedev", BOT), "schema");
        write(head, BOT, "{\"repo\":\"somedev/firestone\",\"releases\":[" + json(botRelease("v1.2.0")) + ","
                + json(botRelease("v1.2.0")) + "]}");
        assertRefused(check("somedev", BOT), "no tag twice");
        write(head, BOT, "{\"repo\":\"somedev/firestone\",\"releases\":[" + json(pluginRelease("v1.2.0")) + "]}");
        assertRefused(check("somedev", BOT), "schema");
    }

    @Test
    void a_release_made_by_someone_else_is_refused() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        assertRefused(check("mallory", BOT), "made by somedev, not mallory");
    }

    @Test
    void an_actions_release_passes_for_the_owner_of_a_user_repository() throws IOException {
        facts.release("somedev/firestone", "v1.2.0", EntryGate.ACTIONS_BOT);
        write(head, BOT, json(newBot("somedev/firestone", "v1.2.0")));
        assertEquals(List.of(), check("somedev", BOT));
    }

    @Test
    void an_actions_release_of_an_organisation_is_refused_with_the_way_out() throws IOException {
        facts.repo("SomeOrg/bot", 7, "", null).release("SomeOrg/bot", "v1", EntryGate.ACTIONS_BOT);
        write(head, "bots/SomeOrg__bot.json", botJson("SomeOrg/bot", "v1"));
        assertRefused(check("somedev", "bots/SomeOrg__bot.json"), "from Studio or the CLI");
    }

    @Test
    void a_listed_entry_keeps_its_repository() throws IOException {
        // The file is named by the repository, a plugin's as a bot's (2026-10-27): another one is another file.
        write(head, SDK, pluginJson("mallory/sdk", "v1"));
        assertRefused(check("mallory", SDK), "rename it to plugins/mallory__sdk.json");
    }

    @Test
    void the_controller_appends_a_release() throws IOException {
        facts.release(SDK_REPO, "v2.2.0", "LiQiyeDev");
        write(head, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0"));
        assertEquals(List.of(), check("LiQiyeDev", SDK));
    }

    @Test
    void someone_else_cannot_append_to_an_entry() throws IOException {
        facts.release(SDK_REPO, "v2.2.0", "mallory");
        write(head, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0"));
        assertRefused(check("mallory", SDK), "only they may change it");
    }

    @Test
    void an_append_that_also_edits_an_approved_release_is_refused_naming_it() throws IOException {
        facts.release(SDK_REPO, "v2.2.0", "LiQiyeDev");
        ApprovedRelease moved = new ApprovedRelease("v2.1.0", commitOf("elsewhere"),
                pluginRelease("v2.1.0").jarSha256(), pluginRelease("v2.1.0").pomSha256());
        write(head, SDK, json(new PluginEntry(SDK_REPO, List.of(moved, pluginRelease("v2.2.0")))));
        assertRefused(check("LiQiyeDev", SDK), "release v2.1.0 was edited");
    }

    @Test
    void a_reorder_two_appends_or_a_new_entry_with_two_releases_are_refused() throws IOException {
        facts.release(SDK_REPO, "v2.2.0", "LiQiyeDev").release(SDK_REPO, "v2.3.0", "LiQiyeDev");
        write(base, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0"));
        write(head, SDK, pluginJson(SDK_REPO, "v2.2.0", "v2.1.0"));
        assertRefused(check("LiQiyeDev", SDK), "never edited or reordered");
        write(head, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0", "v2.3.0", "v2.4.0"));
        assertRefused(check("LiQiyeDev", SDK), "appends one release");
        write(head, BOT, botJson("somedev/firestone", "v1.1.0", "v1.2.0"));
        assertRefused(check("somedev", BOT), "lists one release");
    }

    @Test
    void the_controller_removes_a_release_and_nobody_else_does() throws Exception {
        facts.release(SDK_REPO, "v2.2.0", "LiQiyeDev");
        write(base, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0"));
        write(head, SDK, pluginJson(SDK_REPO, "v2.2.0"));
        assertEquals(List.of(), check("LiQiyeDev", SDK));
        assertRefused(check("mallory", SDK), "only they may change it");
        assertEquals(new EntryGate.Change.Remove(List.of("v2.1.0")), EntryGate.Change.between(
                Optional.of(PluginEntry.read(base.resolve(SDK))), PluginEntry.read(head.resolve(SDK))));
    }

    @Test
    void a_bot_detaches_with_its_releases_kept() throws IOException {
        write(base, BOT, botJson("somedev/firestone", "v1.2.0"));
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0")), true)));
        assertEquals(List.of(), check("somedev", BOT));
        write(head, BOT, botJson("somedev/firestone", "v1.2.0") + "\n");
        assertRefused(check("somedev", BOT), "changes nothing");
        facts.release("somedev/firestone", "v1.3.0", "somedev");
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0"), botRelease("v1.3.0")),
                true)));
        assertRefused(check("somedev", BOT), "a pull request of its own");
    }

    @Test
    void the_controller_or_an_admin_yanks_and_unyanks_a_release_and_nobody_else_does() throws Exception {
        admins();
        write(base, BOT, botJson("somedev/firestone", "v1.2.0"));
        write(head, BOT, yanked("v1.2.0", "Deletes saves.", Instant.now()));
        assertEquals(List.of(), check("somedev", BOT));
        assertEquals(List.of(), check("BotMakerDev", ADMIN_ID, BOT));
        assertRefused(check("mallory", 9, BOT), "only they may change it");
        assertEquals(new EntryGate.Change.Yank("v1.2.0", new ApprovedRelease.Yanked("Deletes saves.",
                        BotEntry.read(head.resolve(BOT)).newest().yanked().at())),
                EntryGate.Change.between(Optional.of(BotEntry.read(base.resolve(BOT))),
                        BotEntry.read(head.resolve(BOT))));

        Files.copy(head.resolve(BOT), base.resolve(BOT), StandardCopyOption.REPLACE_EXISTING);
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        assertEquals(List.of(), check("somedev", BOT), "unyank");
        assertRefused(check("mallory", 9, BOT), "only they may change it");
        write(head, BOT, yanked("v1.2.0", "Another reason.", Instant.now()));
        assertRefused(check("somedev", BOT), "already yanked");
    }

    @Test
    void a_yank_that_also_edits_the_release_or_yanks_two_is_refused() throws IOException {
        facts.release("somedev/firestone", "v1.3.0", "somedev");
        write(base, BOT, botJson("somedev/firestone", "v1.2.0", "v1.3.0"));
        ApprovedRelease.Yanked why = new ApprovedRelease.Yanked("Broken.", Instant.now().toString());
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(
                ApprovedRelease.ofBot("v1.2.0", commitOf("elsewhere")).yank(why), botRelease("v1.3.0")), false)));
        assertRefused(check("somedev", BOT), "release v1.2.0 was edited");
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(
                botRelease("v1.2.0").yank(why), botRelease("v1.3.0").yank(why)), false)));
        assertRefused(check("somedev", BOT), "yanks or unyanks one release");
    }

    @Test
    void a_yank_reason_is_1_to_300_characters_and_its_time_within_a_day() throws IOException {
        write(base, BOT, botJson("somedev/firestone", "v1.2.0"));
        write(head, BOT, yanked("v1.2.0", "x".repeat(300), Instant.now()));
        assertEquals(List.of(), check("somedev", BOT));
        write(head, BOT, yanked("v1.2.0", "x".repeat(301), Instant.now()));
        assertRefused(check("somedev", BOT), "1 to 300 characters");
        write(head, BOT, yanked("v1.2.0", "", Instant.now()));
        assertRefused(check("somedev", BOT), "not an entry of this schema");
        write(head, BOT, yanked("v1.2.0", "Old.", Instant.now().minus(Duration.ofDays(5))));
        assertEquals(List.of(), check("somedev", BOT), "checks run again days later still pass");
        write(head, BOT, yanked("v1.2.0", "Soon.", Instant.now().plus(Duration.ofDays(2))));
        assertRefused(check("somedev", BOT), "more than a day ahead");
        write(head, BOT, yanked("v1.2.0", "Soon.", null));
        assertRefused(check("somedev", BOT), "not an ISO-8601 time");
    }

    @Test
    void a_new_or_appended_release_is_never_listed_yanked() throws IOException {
        ApprovedRelease.Yanked why = new ApprovedRelease.Yanked("Broken.", Instant.now().toString());
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0").yank(why)), false)));
        assertRefused(check("somedev", BOT), "never listed yanked");
        facts.release("somedev/firestone", "v1.3.0", "somedev");
        write(base, BOT, botJson("somedev/firestone", "v1.2.0"));
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0"),
                botRelease("v1.3.0").yank(why)), false)));
        assertRefused(check("somedev", BOT), "never listed yanked");
    }

    @Test
    void an_approved_plugin_release_is_otherwise_never_edited() throws IOException {
        ApprovedRelease held = pluginRelease("v2.1.0");
        write(head, SDK, json(new PluginEntry(SDK_REPO, List.of(new ApprovedRelease(held.tag(), held.commit(),
                FakeFacts.shaOf("another jar"), held.pomSha256())))));
        assertRefused(check("LiQiyeDev", SDK), "release v2.1.0 was edited");
    }

    private static final String MOVED = "bots/newdev__firestone2.json";

    /** Firestone listed in the base, GitHub naming it newdev/firestone2 now; the head without the old file. */
    private BotEntry renamedOnGitHub() throws IOException {
        write(base, BOT, botJson("somedev/firestone", "v1.2.0"));
        Files.delete(head.resolve(BOT));
        facts.repo("somedev/firestone", 2, "newdev/firestone2", "Idle runs.", null)
                .repo("newdev/firestone2", 2, "newdev/firestone2", "Idle runs.", null);
        return BotEntry.read(base.resolve(BOT));
    }

    @Test
    void moveSameRepoId() throws Exception {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        BotEntry held = renamedOnGitHub();
        write(head, MOVED, json(held.moved("newdev/firestone2", 2)));
        assertEquals(List.of(), check(EntryGate.ACTIONS_BOT, BOT, MOVED), "nobody's control is asked");
        assertEquals(List.of("somedev/firestone"), BotEntry.read(head.resolve(MOVED)).formerly());
        assertEquals(new EntryGate.Change.Move("somedev/firestone"),
                EntryGate.Change.moved(held, BotEntry.read(head.resolve(MOVED))));
    }

    @Test
    void moveDifferentRepoId() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        BotEntry held = renamedOnGitHub();
        facts.repoWithId("newdev/firestone2", "newdev/firestone2", 777);
        write(head, MOVED, json(held.moved("newdev/firestone2", 2)));
        assertRefused(check("newdev", BOT, MOVED), "not resolve");
    }

    @Test
    void moveToASlugGitHubNoLongerNames() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        BotEntry held = renamedOnGitHub();
        facts.repo("newdev/firestone2", 2, "third/firestone3", "", null)
                .repo("somedev/firestone", 2, "third/firestone3", "", null);
        write(head, MOVED, json(held.moved("newdev/firestone2", 2)));
        assertRefused(check("newdev", BOT, MOVED), "names this repository third/firestone3 now");
    }

    @Test
    void moveChangesReleases() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        BotEntry held = renamedOnGitHub();
        facts.release("newdev/firestone2", "v1.3.0", "newdev");
        write(head, MOVED, json(held.moved("newdev/firestone2", 2).appended(botRelease("v1.3.0"))));
        assertRefused(check("newdev", BOT, MOVED), "changes only \"repo\"");
    }

    @Test
    void moveWithoutFormerly() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        renamedOnGitHub();
        write(head, MOVED, botJson("newdev/firestone2", "v1.2.0"));
        assertRefused(check("newdev", BOT, MOVED), "appends somedev/firestone");
    }

    @Test
    void caseOnlyIsNotAMove() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        BotEntry held = renamedOnGitHub();
        String upper = "bots/SomeDev__firestone.json";
        write(head, upper, json(new BotEntry("SomeDev/firestone", held.releases(), false)));
        assertRefused(check("somedev", BOT, upper), "differ only by case");
    }

    @Test
    void formerlyChangesOnlyByAMove() throws IOException {
        write(base, BOT, botJson("somedev/firestone", "v1.2.0"));
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0")), false,
                List.of("other/name"), 0, 0)));
        assertRefused(check("somedev", BOT), "\"formerly\" changes only with a move");
    }

    @Test
    void aNewEntryNamesNoFormerly() {
        BotEntry head = new BotEntry("somedev/firestone", List.of(botRelease("v1.2.0")), false,
                List.of("victim/popular"), 0, 0);
        try {
            EntryGate.Change.between(Optional.empty(), head);
            throw new AssertionError("a new entry naming formerly passed");
        } catch (EntryGate.Refused refused) {
            assertTrue(refused.getMessage().contains("a new entry names no \"formerly\""), refused.getMessage());
        }
    }

    /** Firestone's entry with {@code tag} yanked for {@code reason} at {@code at}, or an unreadable time for null. */
    private static String yanked(String tag, String reason, Instant at) {
        ApprovedRelease.Yanked why = new ApprovedRelease.Yanked("REASON", at == null ? "yesterday" : at.toString());
        return json(new BotEntry("somedev/firestone", List.of(botRelease(tag).yank(why)), false))
                .replace("\"REASON\"", "\"" + reason + "\"");
    }

    @Test
    void a_tag_that_points_elsewhere_than_the_pinned_commit_is_refused() throws IOException {
        facts.release(SDK_REPO, "v2.2.0", "LiQiyeDev");
        facts.commits.put(SDK_REPO + "@v2.2.0", commitOf("moved"));
        write(head, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0"));
        assertRefused(check("LiQiyeDev", SDK), "not the pinned commit");
    }

    @Test
    void a_pin_that_is_no_hash_is_refused() throws IOException {
        write(head, BOT, json(new BotEntry("somedev/firestone", List.of(ApprovedRelease.ofBot("v1.2.0", "abc")),
                false)));
        assertRefused(check("somedev", BOT), "not a full commit hash");
    }

    @Test
    void only_the_controller_removes_an_entry_even_when_its_repository_answers_404() throws IOException {
        Files.delete(head.resolve(SDK));
        assertRefused(check("mallory", SDK), "only whoever controls");
        assertEquals(List.of(), check("LiQiyeDev", SDK));
        facts.repos.remove(SDK_REPO);
        facts.releases.remove(SDK_REPO + "@v2.1.0");
        assertRefused(check("mallory", SDK), "only whoever controls");
    }

    @Test
    void a_pull_request_opened_by_an_action_controls_nothing() throws IOException {
        facts.release("somedev/firestone", "v1.2.0", EntryGate.ACTIONS_BOT);
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        assertRefused(check(EntryGate.ACTIONS_BOT, BOT), "from Studio or the CLI");
    }

    @Test
    void an_admin_may_change_somebody_elses_entry() throws IOException {
        admins();
        facts.release(SDK_REPO, "v2.2.0", "somebody-else");
        write(head, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0"));
        assertEquals(List.of(), check("BotMakerDev", ADMIN_ID, SDK));
        assertRefused(check("mallory", 9, SDK), "only they may change it");
    }

    @Test
    void an_admin_may_remove_somebody_elses_entry() throws IOException {
        admins();
        Files.delete(head.resolve(SDK));
        assertEquals(List.of(), check("BotMakerDev", ADMIN_ID, SDK));
    }

    @Test
    void a_login_that_matches_an_admin_but_not_its_id_is_no_admin() throws IOException {
        admins();
        Files.delete(head.resolve(SDK));
        assertRefused(check("Admin", 0, SDK), "only whoever controls");
        assertRefused(check("Admin", 12345, SDK), "only whoever controls");
    }

    @Test
    void an_admin_still_needs_a_published_release() throws IOException {
        admins();
        write(head, SDK, pluginJson(SDK_REPO, "v2.1.0", "v9"));
        assertRefused(check("BotMakerDev", ADMIN_ID, SDK), "no GitHub Release v9");
        facts.releases.put(SDK_REPO + "@v9", new EntryFacts.Release("LiQiyeDev", true, false));
        assertRefused(check("BotMakerDev", ADMIN_ID, SDK), "draft");
    }

    @Test
    void a_changed_path_is_never_read_as_a_flag() {
        assertEquals(2, EntryGate.run(new String[]{head.toString(), "--author", "somedev", "--base",
                base.toString(), "--author", "victim", BOT}, facts), "a path outside -- or @file is refused");
    }

    @Test
    void a_draft_or_a_prerelease_is_refused() throws IOException {
        facts.releases.put("somedev/firestone@v1.2.0", new EntryFacts.Release("somedev", false, true));
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        assertRefused(check("somedev", BOT), "prerelease");
        facts.releases.put("somedev/firestone@v1.2.0", new EntryFacts.Release("somedev", true, false));
        assertRefused(check("somedev", BOT), "draft");
    }

    @Test
    void a_tag_with_no_release_is_refused() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v9"));
        assertRefused(check("somedev", BOT), "no GitHub Release v9");
    }

    @Test
    void an_entry_differing_only_by_case_from_a_listed_one_is_refused() throws IOException {
        write(base, BOT, botJson("somedev/firestone", "v1.2.0"));
        facts.repo("SomeDev/Firestone", 2, "", null).release("SomeDev/Firestone", "v1.2.0", "somedev");
        write(head, "bots/SomeDev__Firestone.json", botJson("SomeDev/Firestone", "v1.2.0"));
        assertRefused(check("somedev", "bots/SomeDev__Firestone.json"), "differs only by case");
    }

    @Test
    void a_symbolic_link_is_refused() throws IOException {
        Path target = Files.writeString(head.resolve("elsewhere.json"), botJson("somedev/firestone", "v1.2.0"));
        Files.createDirectories(head.resolve("bots"));
        Files.createSymbolicLink(head.resolve(BOT), target);
        assertRefused(check("somedev", BOT), "symbolic link");
    }

    @Test
    void without_the_base_tree_nothing_is_decided() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        assertRefused(EntryGate.check(new EntryGate.Request(head, Optional.empty(), List.of(BOT), "somedev", 0),
                facts), "without --base");
    }

    @Test
    void the_invocation_is_checked_before_anything_runs() {
        assertEquals(2, EntryGate.run(new String[]{head.toString()}, facts));
        assertEquals(2, EntryGate.run(new String[]{head.toString(), "--author", "somedev", "--part", "some",
                "--", BOT}, facts));
    }

    @Test
    void the_rules_part_runs_no_kind_check_and_the_kind_part_still_wants_one_entry() throws IOException {
        write(head, BOT, botJson("somedev/firestone", "v1.2.0"));
        assertEquals(0, EntryGate.run(new String[]{head.toString(), "--author", "somedev", "--base",
                base.toString(), "--part", "rules", "--", BOT}, facts), "no Maven build of the bot");
        assertEquals(1, EntryGate.run(new String[]{head.toString(), "--author", "somedev", "--part", "kind",
                "--", BOT, "README.md"}, facts));
        assertEquals(1, EntryGate.run(new String[]{head.toString(), "--author", "somedev", "--part", "kind",
                "--", "catalog.json"}, facts));
        assertEquals(1, EntryGate.run(new String[]{head.toString(), "--author", "somedev", "--part", "kind",
                "--", BOT}, facts), "the kind's checks need the base to know the approved release");
        write(head, BOT, botJson("somedev/firestone", "--upload-pack=x"));
        assertEquals(1, EntryGate.run(new String[]{head.toString(), "--author", "somedev", "--base",
                base.toString(), "--part", "kind", "--", BOT}, facts), "a tag that would reach git as a flag");
    }

    @Test
    void a_removal_runs_no_kind_check() throws IOException {
        facts.release(SDK_REPO, "v2.2.0", "LiQiyeDev");
        write(base, SDK, pluginJson(SDK_REPO, "v2.1.0", "v2.2.0"));
        assertEquals(0, EntryGate.run(new String[]{head.toString(), "--author", "LiQiyeDev", "--base",
                base.toString(), "--part", "kind", "--", SDK}, facts), "nothing downloads for a removal");
    }

    /** A bot's first entry as {@code bot publish} writes it, carrying the ids GitHub gives. */
    private BotEntry newBot(String repo, String tag) {
        return new BotEntry(repo, List.of(botRelease(tag)), false).identified(facts.repo(repo).orElseThrow());
    }

    private List<Finding> check(String author, String... changed) {
        return check(author, 0, changed);
    }

    private List<Finding> check(String author, long authorId, String... changed) {
        return EntryGate.check(new EntryGate.Request(head, Optional.of(base), List.of(changed), author, authorId),
                facts);
    }

    /** The catalog's current publishers.json: one admin, BotMakerDev, by id. */
    private void admins() throws IOException {
        write(base, Publishers.FILE, "{\"admin\":[{\"id\":" + ADMIN_ID + ",\"login\":\"Admin\"}],\"trusted\":[]}");
    }

    private static void assertRefused(List<Finding> findings, String expected) {
        assertTrue(Finding.refused(findings), "refused: " + findings);
        assertTrue(findings.stream().anyMatch(f -> f.message().contains(expected)),
                "a finding saying \"" + expected + "\": " + findings);
    }

    private static void write(Path root, String path, String json) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }
}
