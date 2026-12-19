// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PluginModulesTest {

    private static final String PLUGIN = "<project><artifactId>thing-plugin</artifactId><properties>"
            + "<botmaker.plugin>com.somedev.ThingPlugin</botmaker.plugin></properties></project>";
    private static final String LIBRARY = "<project><artifactId>thing</artifactId></project>";
    private static final String AGGREGATOR = "<project><artifactId>thing-repo</artifactId>"
            + "<modules><module>thing</module><module> thing-plugin </module></modules></project>";

    @TempDir
    Path dir;

    @Test
    void a_root_pom_that_declares_the_plugin_is_the_plugin() throws IOException {
        PluginModules.Found found = PluginModules.find(texts(Map.of("", PLUGIN))).orElseThrow();
        assertEquals("", found.module());
        assertEquals("com.github.somedev:thing", found.coordinate("somedev", "thing"));
    }

    @Test
    void the_one_module_that_declares_it_is_named_by_module() throws IOException {
        PluginModules.Found found = PluginModules.find(texts(Map.of("", AGGREGATOR, "thing", LIBRARY,
                "thing-plugin", PLUGIN))).orElseThrow();
        assertEquals("thing-plugin", found.module());
        assertEquals("com.github.somedev.thing:thing-plugin", found.coordinate("somedev", "thing"));
    }

    @Test
    void none_or_two_declaring_modules_find_nothing() throws IOException {
        assertEquals(Optional.empty(), PluginModules.find(texts(Map.of("", AGGREGATOR, "thing", LIBRARY))));
        assertEquals(Optional.empty(), PluginModules.find(texts(Map.of("", AGGREGATOR, "thing", PLUGIN,
                "thing-plugin", PLUGIN))));
        assertEquals(Optional.empty(), PluginModules.find(texts(Map.of())));
    }

    /** A catalog entry's repository is anyone's: a module or artifactId that is not a plain name finds nothing. */
    @Test
    void a_module_or_artifact_that_is_not_a_plain_name_finds_nothing() throws IOException {
        String climbing = "<project><modules><module>../other</module></modules></project>";
        assertEquals(Optional.empty(), PluginModules.find(texts(Map.of("", climbing, "../other", PLUGIN))));
        String odd = PLUGIN.replace("thing-plugin", "x/../y?z");
        assertEquals(Optional.empty(), PluginModules.find(texts(Map.of("", AGGREGATOR, "thing-plugin", odd))));
        String many = "<project><modules>" + "<module>m</module>".repeat(PluginModules.MAX_MODULES + 1)
                + "</modules></project>";
        assertEquals(Optional.empty(), PluginModules.find(texts(Map.of("", many, "m", PLUGIN))));
    }

    @Test
    void a_working_copy_resolves_to_its_plugin_module() throws IOException {
        Files.writeString(dir.resolve("pom.xml"), AGGREGATOR);
        Files.createDirectories(dir.resolve("thing"));
        Files.writeString(dir.resolve("thing/pom.xml"), LIBRARY);
        Files.createDirectories(dir.resolve("thing-plugin"));
        Files.writeString(dir.resolve("thing-plugin/pom.xml"), PLUGIN);
        assertEquals(dir.resolve("thing-plugin"), PluginModules.local(dir));
        Path single = Files.createDirectories(dir.resolve("single"));
        Files.writeString(single.resolve("pom.xml"), PLUGIN);
        assertEquals(single, PluginModules.local(single));
    }

    private static PluginModules.Texts texts(Map<String, String> poms) {
        return module -> Optional.ofNullable(poms.get(module));
    }
}
