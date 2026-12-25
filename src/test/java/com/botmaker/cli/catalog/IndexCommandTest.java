// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The index following GitHub's renames and transfers (spec 2026-11-21 § 3). */
class IndexCommandTest {

    private static final PluginEntry THING = new PluginEntry("somedev/thing", List.of(FakeFacts.pluginRelease("v1")));

    @TempDir
    Path dir;

    @Test
    void movesListsRenamed() {
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "newdev/thing2", "", null);
        List<IndexCommand.Move> moves = IndexCommand.moves(List.of(THING), facts);
        assertEquals(List.of(new IndexCommand.Move(THING, THING.moved("newdev/thing2", 2))), moves);
        assertEquals(List.of("somedev/thing"), moves.getFirst().to().formerly());
    }

    @Test
    void aRenameBackDropsTheSlugFromFormerly() {
        PluginEntry back = THING.moved("newdev/thing2", 2).moved("somedev/thing", 2);
        assertEquals("somedev/thing", back.repo());
        assertEquals(List.of("newdev/thing2"), back.formerly());
    }

    @Test
    void movesSkipsCaseOnly() {
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "SomeDev/Thing", "", null);
        assertEquals(List.of(), IndexCommand.moves(List.of(THING), facts));
        assertEquals(List.of(), IndexCommand.moves(List.of(THING), new FakeFacts()), "a repository gone is left");
    }

    @Test
    void moveChangeRenamesFile() throws IOException {
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "newdev/thing2", "A thing.", null)
                .repo("newdev/thing2", 2, "newdev/thing2", "A thing.", null)
                .release("newdev/thing2", "v1", "newdev")
                .pom("newdev/thing2", "v1", "<project><name>Thing</name></project>");
        PluginEntry thing = THING.identified(facts.repo("somedev/thing").orElseThrow());
        entry(thing);
        List<String> said = new ArrayList<>();

        assertTrue(IndexCommand.write(dir, facts, "2026-11-21T18:00:00Z", said::add));

        assertFalse(Files.exists(dir.resolve("plugins/somedev__thing.json")));
        PluginEntry moved = PluginEntry.read(dir.resolve("plugins/newdev__thing2.json"));
        assertEquals(thing.moved("newdev/thing2", 2), moved);
        assertEquals(List.of("moved somedev/thing to newdev/thing2"), said);
        Catalog.Plugin listed = Catalog.read(dir.resolve(Catalog.FILE)).orElseThrow().plugins().getFirst();
        assertEquals("newdev/thing2", listed.repo());
        assertEquals(List.of("somedev/thing"), listed.formerly());
    }

    @Test
    void aMoveOntoAnEntryAlreadyListedIsLeft() throws IOException {
        Files.createDirectories(dir.resolve("plugins"));
        Files.writeString(dir.resolve(EntryPath.plugin(THING.repo())), FakeFacts.json(THING));
        PluginEntry other = new PluginEntry("newdev/thing2", List.of(FakeFacts.pluginRelease("v1")));
        Files.writeString(dir.resolve(EntryPath.plugin(other.repo())), FakeFacts.json(other));
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "newdev/thing2", "", null)
                .repo("newdev/thing2", 2, "newdev/thing2", "", null);
        List<String> said = new ArrayList<>();

        IndexCommand.write(dir, facts, "2026-11-21T18:00:00Z", said::add);

        assertTrue(Files.exists(dir.resolve("plugins/somedev__thing.json")), "left for the admin");
        assertTrue(said.getFirst().startsWith("not moved"), said.toString());
    }

    @Test
    void aMoveOntoANameAnotherEntryHadFormerlyIsLeft() throws IOException {
        entry(THING);
        entry(new PluginEntry("newdev/thing2", List.of(FakeFacts.pluginRelease("v1"))).moved("third/other", 0));
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "newdev/thing2", "", null)
                .repo("newdev/thing2", 2, "newdev/thing2", "", null).repo("third/other", 3, "", null);
        List<String> said = new ArrayList<>();

        IndexCommand.write(dir, facts, "2026-11-21T18:00:00Z", said::add);

        assertTrue(Files.exists(dir.resolve("plugins/somedev__thing.json")), "left for the admin");
        assertTrue(said.getFirst().startsWith("not moved") && said.getFirst().contains("third/other"), said.toString());
    }

    @Test
    void aMoveOntoANameTheCatalogListsForAnotherRepositoryIsLeft() throws IOException {
        entry(THING);
        BotEntry bot = new BotEntry("newdev/thing2", List.of(FakeFacts.botRelease("v1")), false, List.of(), 777, 7);
        Files.createDirectories(dir.resolve("bots"));
        Files.writeString(dir.resolve(EntryPath.of(bot)), FakeFacts.json(bot));
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "newdev/thing2", "", null)
                .repo("newdev/thing2", 2, "newdev/thing2", "", null);
        List<String> said = new ArrayList<>();

        IndexCommand.write(dir, facts, "2026-11-21T18:00:00Z", said::add);

        assertTrue(Files.exists(dir.resolve("plugins/somedev__thing.json")), "left for the admin");
        assertTrue(said.stream().anyMatch(s -> s.startsWith("not moved: somedev/thing")), said.toString());
    }

    /** A repository renamed back to a name it had, listed as a bot and as a plugin: neither stands in the other's way. */
    @Test
    void anotherEntryOfTheSameRepositoryHoldsNoMoveBack() throws IOException {
        entry(THING.moved("newdev/thing2", 0));
        BotEntry bot = new BotEntry("somedev/thing", List.of(FakeFacts.botRelease("v1")), false)
                .moved("newdev/thing2", 0);
        Files.createDirectories(dir.resolve("bots"));
        Files.writeString(dir.resolve(EntryPath.of(bot)), FakeFacts.json(bot));
        FakeFacts facts = new FakeFacts().repo("newdev/thing2", 2, "somedev/thing", "", null)
                .repo("somedev/thing", 2, "somedev/thing", "", null);

        IndexCommand.write(dir, facts, "2026-11-21T18:00:00Z");

        assertTrue(Files.exists(dir.resolve("plugins/somedev__thing.json")));
        assertTrue(Files.exists(dir.resolve("bots/somedev__thing.json")));
    }

    @Test
    void anEntryWhoseNameIsAnotherRepositoryNowIsLeftOutAndSaid() throws IOException {
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "A thing.", null)
                .release("somedev/thing", "v1", "somedev")
                .pom("somedev/thing", "v1", "<project><name>Thing</name></project>");
        entry(THING.identified(facts.repo("somedev/thing").orElseThrow()));
        List<String> said = new ArrayList<>();
        IndexCommand.write(dir, facts, "2026-11-21T18:00:00Z", said::add);
        assertEquals(List.of("somedev/thing"), listed());
        assertEquals(List.of(), said);

        facts.repoWithId("somedev/thing", "somedev/thing", 777);
        IndexCommand.write(dir, facts, "2026-11-22T18:00:00Z", said::add);
        assertEquals(List.of(), listed());
        assertEquals(1, said.size(), said.toString());
        assertTrue(said.getFirst().startsWith("left out: somedev/thing"), said.toString());

        facts.repoWithId("somedev/thing", "newdev/thing2", 777).repoWithId("newdev/thing2", "newdev/thing2", 777);
        said.clear();
        IndexCommand.write(dir, facts, "2026-11-23T18:00:00Z", said::add);
        assertTrue(Files.exists(dir.resolve("plugins/somedev__thing.json")), "not moved after another repository");
        assertTrue(said.getFirst().startsWith("left out: somedev/thing"), said.toString());
    }

    @Test
    void anEntryWithNoIdsIsListedAndSaid() throws IOException {
        entry(THING);
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "A thing.", null)
                .release("somedev/thing", "v1", "somedev")
                .pom("somedev/thing", "v1", "<project><name>Thing</name></project>");
        List<String> said = new ArrayList<>();
        IndexCommand.write(dir, facts, "2026-11-21T18:00:00Z", said::add);
        assertEquals(List.of("somedev/thing"), listed());
        assertEquals(1, said.size(), said.toString());
        assertTrue(said.getFirst().contains("\"repositoryId\""), said.toString());
    }

    /** A pom GitHub did not serve never takes a bot out of the index: the run stops, or the bot keeps its row. */
    @Test
    void aPomGitHubDidNotServeUnlistsNoBot() throws IOException {
        FakeFacts facts = thingAndItsBot();
        IndexCommand.write(dir, facts, "2026-12-25T10:00:00Z");
        String before = Files.readString(dir.resolve(Catalog.FILE));
        assertEquals(List.of("somedev/firestone"), Catalog.read(dir.resolve(Catalog.FILE)).orElseThrow().bots()
                .stream().map(Catalog.Bot::repo).toList());

        FakeFacts noModule = thingAndItsBot().failing("somedev/thing", "v1", "thing-plugin/pom.xml");
        assertThrows(UncheckedIOException.class, () -> IndexCommand.write(dir, noModule, "2026-12-25T11:00:00Z"));
        assertEquals(before, Files.readString(dir.resolve(Catalog.FILE)));

        FakeFacts noBot = thingAndItsBot().failing("somedev/firestone", "v1.2.0", "");
        assertFalse(IndexCommand.write(dir, noBot, "2026-12-25T12:00:00Z"), "its previous facts stand");
        assertEquals(before, Files.readString(dir.resolve(Catalog.FILE)));
    }

    /** A plugin that is a module of its repository, and a bot whose one plugin it is. */
    private FakeFacts thingAndItsBot() throws IOException {
        entry(THING);
        Files.createDirectories(dir.resolve("bots"));
        Files.writeString(dir.resolve(EntryPath.bot("somedev/firestone")),
                FakeFacts.botJson("somedev/firestone", "v1.2.0"));
        return new FakeFacts().repo("somedev/thing", 2, "A thing.", null).release("somedev/thing", "v1", "somedev")
                .repo("somedev/firestone", 2, "Idle runs.", null).release("somedev/firestone", "v1.2.0", "somedev")
                .pom("somedev/thing", "v1", "<project><artifactId>thing-repo</artifactId><modules>"
                        + "<module>thing-plugin</module></modules></project>")
                .file("somedev/thing", "v1", "thing-plugin/pom.xml", "<project><artifactId>thing-plugin</artifactId>"
                        + "<name>Thing</name><properties><botmaker.plugin>a.Thing</botmaker.plugin></properties>"
                        + "</project>")
                .pom("somedev/firestone", "v1.2.0", "<project><dependencies><dependency>"
                        + "<groupId>com.github.somedev.thing</groupId><artifactId>thing-plugin</artifactId>"
                        + "<version>v1.0.0</version></dependency></dependencies></project>");
    }

    private List<String> listed() throws IOException {
        return Catalog.read(dir.resolve(Catalog.FILE)).orElseThrow().plugins().stream().map(Catalog.Plugin::repo)
                .toList();
    }

    private void entry(PluginEntry entry) throws IOException {
        Files.createDirectories(dir.resolve("plugins"));
        Files.writeString(dir.resolve(EntryPath.plugin(entry.repo())), FakeFacts.json(entry));
    }
}
