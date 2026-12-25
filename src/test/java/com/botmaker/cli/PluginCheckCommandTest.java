// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code plugin check} of a plugin whose classpath holds no library, Maven answered by the project's own wrapper. */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "the wrapper is a shell script")
class PluginCheckCommandTest {

    @TempDir
    Path dir;

    private record Said(int exit, String out) {
    }

    @Test
    void aLibraryNotFoundIsNoPass() throws IOException {
        plugin("thing-plugin", "");
        Said said = check();
        assertEquals(1, said.exit(), said.out());
        assertTrue(said.out().startsWith("No library to compare: the plugin depends on no 'thing'"), said.out());
        assertFalse(said.out().contains("No gap."), said.out());

        Said json = check("--json");
        assertEquals(1, json.exit());
        JsonNode root = new ObjectMapper().readTree(json.out());
        assertTrue(root.path("noLibrary").asText().contains("no 'thing'"), json.out());
        assertTrue(root.path("gaps").isEmpty() && root.path("gaps").isArray(), json.out());
    }

    @Test
    void aPluginMeantToHaveNoLibraryPassesAndSaysSo() throws IOException {
        plugin("thing-plugin", "<botmaker.library>none</botmaker.library>");
        Said said = check();
        assertEquals(0, said.exit(), said.out());
        assertTrue(said.out().startsWith("No library to compare: "), said.out());
        assertTrue(said.out().contains("<botmaker.library>none</botmaker.library>"), said.out());
        assertEquals(0, check("--json").exit());
    }

    @Test
    void onlyThePropertysNoneExcusesIt() throws IOException {
        plugin("thing-plugin", "<botmaker.library>true</botmaker.library>");
        assertEquals(1, check().exit());
    }

    /** A plugin project named {@code artifactId}, and a Maven that compiles nothing and names an empty classpath. */
    private void plugin(String artifactId, String property) throws IOException {
        Files.writeString(dir.resolve("pom.xml"), "<project><groupId>com.example</groupId><artifactId>" + artifactId
                + "</artifactId><version>0.1.0</version><properties><botmaker.plugin>p.ThingPlugin</botmaker.plugin>"
                + property + "</properties></project>");
        Path source = dir.resolve("src/main/java/p/ThingPlugin.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package p;\npublic final class ThingPlugin {}\n");
        Path maven = dir.resolve("mvnw");
        Files.writeString(maven, "#!/bin/sh\nmkdir -p target && : > target/botmaker-engine-classpath.txt\n");
        assertTrue(maven.toFile().setExecutable(true));
    }

    private Said check(String... options) {
        String[] argv = new String[options.length + 4];
        argv[0] = "plugin";
        argv[1] = "check";
        argv[2] = "--quiet";
        argv[3] = dir.toString();
        System.arraycopy(options, 0, argv, 4, options.length);
        PrintStream was = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            return new Said(Main.run(argv), out.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(was);
        }
    }
}
