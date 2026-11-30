// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreProcessTest {

    @Test
    void theCoreRunsOnStudiosClassesAsCoreLauncherWritesIt() {
        Path java = Path.of("jdk", "bin", "java");
        Path classes = Path.of("umbrella", "botmaker-studio", "target", "classes");
        Path dir = Path.of("cache");
        assertEquals(List.of(java.toString(), "--enable-native-access=ALL-UNNAMED", "-cp",
                        classes + File.pathSeparator + "a.jar" + File.pathSeparator + "b.jar",
                        "com.botmaker.core.server.CoreMain", "--dir", dir.toString()),
                CoreProcess.coreCommand(java, classes, "a.jar" + File.pathSeparator + "b.jar", dir));
        assertEquals(classes.toString(), CoreProcess.coreCommand(java, classes, "", dir).get(3),
                "no dependency: the classes alone, no trailing separator");
    }

    @Test
    void studiosClasspathIsResolvedOfflineIntoTheCoresFolder() {
        Path out = Path.of("cache", "core-classpath.txt");
        assertEquals(List.of("mvn", "-B", "-o", "-q", "-pl", "botmaker-studio",
                "org.apache.maven.plugins:maven-dependency-plugin:3.6.1:build-classpath",
                "-Dmdep.includeScope=runtime", "-Dmdep.outputFile=" + out), CoreProcess.resolveCommand("mvn", out));
    }

    @Test
    void theCoreRunsFromCopiesWhileTheSavedCommandKeepsTheOriginals(@TempDir Path dir) throws IOException {
        Path classes = Files.createDirectories(dir.resolve("classes"));
        Path cache = Files.createDirectory(dir.resolve("cache"));
        List<String> saved = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", classes.toString(), "NoSuchCore");
        new ObjectMapper().writeValue(cache.resolve(CoreProcess.COMMAND_FILE).toFile(), Map.of("command", saved));

        Optional<String> why = new CoreProcess(cache, () -> false).start();

        assertTrue(why.orElseThrow().contains("stopped as it started"), why.orElseThrow());
        assertEquals(saved, CoreProcess.command(cache).orElseThrow());
        try (Stream<Path> copies = Files.list(cache.resolve("core-cp"))) {
            assertTrue(copies.anyMatch(Files::isDirectory), "it ran from a copy");
        }
    }

    @Test
    void withNoSavedCommandAndNoCheckoutItSaysHowToGiveOne(@TempDir Path dir) {
        Optional<String> why = new CoreProcess(dir, () -> false).start();
        assertTrue(why.orElseThrow().contains("--umbrella"), why.orElseThrow());
    }

    @Test
    void aCheckoutWhoseStudioIsNotBuiltSaysToBuildIt(@TempDir Path dir) throws IOException {
        Path checkout = Files.createDirectory(dir.resolve("botmaker"));
        Optional<String> why = new CoreProcess(dir.resolve("cache"), () -> false, () -> false, Optional.of(checkout))
                .start();
        assertTrue(why.orElseThrow().contains("mvn -pl botmaker-studio -am install"), why.orElseThrow());
    }

    @Test
    void aCoreEndingIsWaitedOutBeforeTheOneThatAnswersIsTaken(@TempDir Path dir) {
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(400);
        // The ending core answers its hello to the end, as CoreServer does while its exit hook runs.
        long before = System.nanoTime();
        Optional<String> why = new CoreProcess(dir, () -> true, () -> System.nanoTime() < until, Optional.empty())
                .start();
        assertTrue(why.isEmpty(), why.toString());
        assertTrue(System.nanoTime() - before >= TimeUnit.MILLISECONDS.toNanos(400), "no start meanwhile");
    }
}
