// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PomFactsTest {

    private static final PluginEntry THING = new PluginEntry("somedev/thing",
            List.of(FakeFacts.pluginRelease("v1")));
    private static final BotEntry BOT = new BotEntry("somedev/firestone", List.of(FakeFacts.botRelease("v1.2.0")),
            false);
    private static final Map<String, String> IDS = Map.of(PomFacts.key("com.github.somedev", "thing"), THING.repo());

    @TempDir
    Path dir;

    @Test
    void a_plugin_pom_gives_its_name_contract_floor_and_editor_dependencies() {
        FakeFacts poms = new FakeFacts().pom("somedev/thing", "v1", """
                <project>
                  <name>${pretty}</name>
                  <properties><pretty>The Thing</pretty><contract>0.11.0</contract></properties>
                  <dependencies>
                    <dependency><groupId>com.github.BotMakerDev</groupId><artifactId>botmaker-studio-api</artifactId>
                      <version>${contract}</version><scope>provided</scope></dependency>
                    <dependency><groupId>io.javalin</groupId><artifactId>javalin</artifactId><version>6.7.0</version>
                      <optional>true</optional></dependency>
                    <dependency><groupId>org.openjfx</groupId><artifactId>javafx-controls</artifactId>
                      <version>25</version><optional>true</optional></dependency>
                    <dependency><groupId>com.google.zxing</groupId><artifactId>core</artifactId>
                      <version>${unknown}</version><optional>true</optional></dependency>
                  </dependencies>
                </project>
                """);
        DerivedFacts.PluginFacts facts = PomFacts.read(List.of(THING), poms, IDS).plugin(THING.repo(), "v1");
        assertEquals("The Thing", facts.name());
        assertEquals("0.11.0", facts.minContractVersion());
        assertEquals(List.of("io.javalin:javalin:6.7.0"), facts.editorDependencies());
    }

    @Test
    void no_name_is_the_repository_name_and_an_unresolved_contract_is_missing() {
        FakeFacts poms = new FakeFacts().pom("somedev/thing", "v1", """
                <project><dependencies>
                  <dependency><groupId>com.github.BotMakerDev</groupId><artifactId>botmaker-studio-api</artifactId>
                    <version>${botmaker.studioapi.version}</version></dependency>
                </dependencies></project>
                """);
        DerivedFacts.PluginFacts facts = PomFacts.read(List.of(THING), poms, IDS).plugin(THING.repo(), "v1");
        assertEquals("thing", facts.name());
        assertNull(facts.minContractVersion());
    }

    @Test
    void a_plugin_on_the_plugin_parent_takes_its_contract_floor_from_the_parent_at_its_tag() {
        String plugin = """
                <project>
                  <parent><groupId>com.github.BotMakerDev</groupId><artifactId>botmaker-plugin-parent</artifactId>
                    <version>v0.1.0</version><relativePath/></parent>
                  <dependencies>
                    <dependency><groupId>com.github.BotMakerDev</groupId><artifactId>botmaker-studio-api</artifactId>
                    </dependency>
                  </dependencies>
                </project>
                """;
        FakeFacts poms = new FakeFacts().pom("somedev/thing", "v1", plugin)
                .pomAtRef("BotMakerDev/botmaker-plugin-parent", "v0.1.0",
                        "<project><properties><botmaker.studioapi.version>v0.13.0</botmaker.studioapi.version>"
                                + "</properties></project>");
        assertEquals("v0.13.0", PomFacts.read(List.of(THING), poms, IDS).plugin(THING.repo(), "v1")
                .minContractVersion());

        // The plugin's own property wins, as it does in Maven.
        FakeFacts overridden = new FakeFacts().pom("somedev/thing", "v1", plugin.replace("<dependencies>",
                        "<properties><botmaker.studioapi.version>v0.12.0</botmaker.studioapi.version></properties>"
                                + "<dependencies>"))
                .pomAtRef("BotMakerDev/botmaker-plugin-parent", "v0.1.0",
                        "<project><properties><botmaker.studioapi.version>v0.13.0</botmaker.studioapi.version>"
                                + "</properties></project>");
        assertEquals("v0.12.0", PomFacts.read(List.of(THING), overridden, IDS).plugin(THING.repo(), "v1")
                .minContractVersion());

        // A parent that cannot be read leaves the floor missing, never guessed.
        assertNull(PomFacts.read(List.of(THING), new FakeFacts().pom("somedev/thing", "v1", plugin), IDS)
                .plugin(THING.repo(), "v1").minContractVersion());
    }

    /**
     * A repository of a library and its plugin (2026-12-19): the plugin is the one module whose pom sets
     * {@code botmaker.plugin}, read under the root pom it names as parent, and JitPack serves it by module.
     */
    @Test
    void a_plugin_module_is_read_under_its_repository_pom_and_named_by_module() {
        FakeFacts poms = new FakeFacts().pom("somedev/thing", "v1", """
                <project>
                  <groupId>com.github.somedev</groupId><artifactId>thing</artifactId><packaging>pom</packaging>
                  <parent><groupId>com.github.BotMakerDev</groupId><artifactId>botmaker-plugin-parent</artifactId>
                    <version>v0.1.0</version><relativePath/></parent>
                  <modules><module>thing</module><module>thing-plugin</module></modules>
                  <properties><basics>v0.5.0</basics></properties>
                  <dependencyManagement><dependencies>
                    <dependency><groupId>com.github.BotMakerDev</groupId><artifactId>botmaker-plugin-basics</artifactId>
                      <version>${basics}</version></dependency>
                  </dependencies></dependencyManagement>
                </project>
                """)
                .file("somedev/thing", "v1", "thing/pom.xml", "<project><artifactId>thing</artifactId></project>")
                .file("somedev/thing", "v1", "thing-plugin/pom.xml", """
                        <project>
                          <artifactId>thing-plugin</artifactId><name>The Thing</name>
                          <properties><botmaker.plugin>com.somedev.ThingPlugin</botmaker.plugin></properties>
                          <dependencies>
                            <dependency><groupId>com.github.BotMakerDev</groupId>
                              <artifactId>botmaker-studio-api</artifactId></dependency>
                            <dependency><groupId>com.github.BotMakerDev</groupId>
                              <artifactId>botmaker-plugin-basics</artifactId></dependency>
                          </dependencies>
                        </project>
                        """)
                .pomAtRef("BotMakerDev/botmaker-plugin-parent", "v0.1.0",
                        "<project><properties><botmaker.studioapi.version>v0.13.0</botmaker.studioapi.version>"
                                + "</properties></project>");
        Map<String, String> ids = Map.of(PomFacts.key("com.github.BotMakerDev", "botmaker-plugin-basics"),
                "BotMakerDev/botmaker-plugin-basics");
        DerivedFacts.PluginFacts facts = PomFacts.read(List.of(THING), poms, ids).plugin(THING.repo(), "v1");
        assertEquals("The Thing", facts.name());
        assertEquals("v0.13.0", facts.minContractVersion());
        assertEquals(List.of(new DerivedFacts.Pin("BotMakerDev/botmaker-plugin-basics", "v0.5.0")), facts.plugins());
        assertEquals("com.github.somedev.thing:thing-plugin", facts.coordinate());
        assertEquals("com.github.somedev.thing:thing-plugin",
                poms.repo("somedev/thing", 2, "A thing.", null).pluginCoordinate(
                        poms.repo("somedev/thing").orElseThrow(), FakeFacts.commitOf("v1")));
    }

    /** A module pom that did not read leaves the release without facts, never read off the repository's pom. */
    @Test
    void a_repository_of_modules_whose_plugin_does_not_read_gives_no_facts() {
        FakeFacts poms = new FakeFacts().pom("somedev/thing", "v1", """
                <project><artifactId>thing</artifactId><name>Thing (repository)</name>
                  <modules><module>thing-plugin</module></modules></project>
                """);
        assertTrue(PomFacts.read(List.of(THING), poms, IDS).plugins().isEmpty());
    }

    @Test
    void a_bot_pom_gives_its_catalog_plugin_pins_ignoring_case() {
        FakeFacts poms = new FakeFacts().pom("somedev/firestone", "v1.2.0", """
                <project><dependencies>
                  <dependency><groupId>com.github.SomeDev</groupId><artifactId>thing</artifactId><version>1.0</version></dependency>
                  <dependency><groupId>org.slf4j</groupId><artifactId>slf4j-api</artifactId><version>2.0</version></dependency>
                </dependencies></project>
                """);
        assertEquals(List.of(new DerivedFacts.Pin(THING.repo(), "1.0")),
                PomFacts.read(List.of(BOT), poms, IDS).bot(BOT.repo(), "v1.2.0"));
    }

    @Test
    void a_plugin_pom_gives_the_catalog_plugins_it_brings() {
        FakeFacts poms = new FakeFacts().pom("somedev/thing", "v1", """
                <project>
                  <properties><botmaker.basics.version>v0.5.0</botmaker.basics.version></properties>
                  <dependencies>
                    <dependency><groupId>com.github.BotMakerDev</groupId><artifactId>botmaker-plugin-basics</artifactId>
                      <version>${botmaker.basics.version}</version></dependency>
                    <dependency><groupId>org.slf4j</groupId><artifactId>slf4j-api</artifactId><version>2.0</version></dependency>
                  </dependencies>
                </project>
                """);
        Map<String, String> ids = Map.of(PomFacts.key("com.github.somedev", "thing"), THING.repo(),
                PomFacts.key("com.github.BotMakerDev", "botmaker-plugin-basics"), "BotMakerDev/botmaker-plugin-basics");
        DerivedFacts.PluginFacts facts = PomFacts.read(List.of(THING), poms, ids).plugin(THING.repo(), "v1");
        assertEquals(List.of(new DerivedFacts.Pin("BotMakerDev/botmaker-plugin-basics", "v0.5.0")), facts.plugins());
    }

    @Test
    void a_pom_with_a_doctype_or_none_at_all_gives_no_facts() {
        FakeFacts poms = new FakeFacts().pom("somedev/thing", "v1", """
                <?xml version="1.0"?>
                <!DOCTYPE project [<!ENTITY secret SYSTEM "file:///etc/hostname">]>
                <project><name>&secret;</name></project>
                """);
        DerivedFacts derived = PomFacts.read(List.of(THING, BOT), poms, IDS);
        assertTrue(derived.plugins().isEmpty());
        assertTrue(derived.botPlugins().isEmpty());
    }

    /** A pom naming no system lists none, which a reader takes as all: a system learned later is not ruled out. */
    @Test
    void a_bot_pom_lists_the_systems_it_names_and_none_for_none() {
        FakeFacts named = new FakeFacts().pom(BOT.repo(), "v1.2.0",
                "<project><properties><botmaker.platforms>macos, linux</botmaker.platforms></properties></project>");
        assertEquals(List.of(Platform.LINUX, Platform.MACOS),
                PomFacts.read(List.of(BOT), named, IDS).botPlatforms(BOT.repo(), "v1.2.0"));
        FakeFacts none = new FakeFacts().pom(BOT.repo(), "v1.2.0", "<project/>");
        assertEquals(List.of(), PomFacts.read(List.of(BOT), none, IDS).botPlatforms(BOT.repo(), "v1.2.0"));
    }

    @Test
    void the_index_writes_the_catalog_once_and_leaves_it_when_nothing_changed() throws IOException {
        Files.createDirectories(dir.resolve("plugins"));
        Files.writeString(dir.resolve(EntryPath.plugin(THING.repo())), FakeFacts.json(THING));
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "A thing.", null)
                .release("somedev/thing", "v1", "somedev")
                .pom("somedev/thing", "v1", "<project><name>Thing</name></project>");

        assertTrue(IndexCommand.write(dir, facts, "2026-10-23T18:00:00Z"));
        Catalog catalog = Catalog.read(dir.resolve(Catalog.FILE)).orElseThrow();
        assertEquals("Thing", catalog.plugins().getFirst().name());
        assertEquals(Rank.COMMUNITY, catalog.plugins().getFirst().rank());
        assertTrue(!IndexCommand.write(dir, facts, "2026-10-24T18:00:00Z"), "unchanged content, unchanged file");
    }
}
