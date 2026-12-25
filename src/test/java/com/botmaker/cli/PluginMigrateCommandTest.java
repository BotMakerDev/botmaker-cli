// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.validate.LastRelease;
import com.botmaker.cli.validate.Owed;
import com.botmaker.cli.validate.PluginSubject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** {@code plugin migrate} answered on a repository whose plugin is one module, at its root. */
class PluginMigrateCommandTest {

    private static final String PLUGIN = "package p.plugin; public final class GoodPlugin {}\n";

    private static final String LAST_API = """
            package p;
            public final class Api {
                public static String gone(String who) { return who; }
            }
            """;

    private static final String API = """
            package p;
            public final class Api {
                private static String said(String who) { return who; }
                @Deprecated(forRemoval = true) public static String ruled(String who) { said("a"); return who; }
                @Deprecated(forRemoval = true) public static String quiet(String who) { said("b"); return who; }
            }
            """;

    @TempDir
    Path dir;

    @Test
    void atTheRepositorysRootTheModulesSourcesAreEdited() throws IOException {
        Path repository = Files.createDirectories(dir.resolve("repository"));
        Files.writeString(repository.resolve("pom.xml"), "<project><artifactId>good-repo</artifactId><modules>"
                + "<module>good-plugin</module></modules></project>");
        Path module = repository.resolve("good-plugin");
        project(module, API);
        Path old = dir.resolve("old");
        project(old, LAST_API);
        Owed owed = Owed.of(PluginSubject.local(List.of(module.resolve("target/classes")), module.resolve("pom.xml"))
                .after(LastRelease.of("v0.1.0", old.resolve("target/classes"), old.resolve("src/main/java"))));

        List<Path> compiled = new ArrayList<>();
        PluginMigrateCommand command = new PluginMigrateCommand(question -> {
            if (question.contains("Why does nothing")) return "it did nothing";
            if (question.contains("[r]estore")) return "r";
            return question.contains("[w]rite") && compiled.isEmpty() && !ruled(module) ? "w" : "d";
        }, folder -> {
            compiled.add(folder);
            return true;
        });
        int exit = command.settle(new Console(true), repository, owed);

        assertTrue(ruled(module), "the rule is written beside the plugin class");
        String api = Files.readString(module.resolve("src/main/java/p/Api.java"));
        assertTrue(api.contains("Dropped(\"it did nothing\")"), api);
        assertTrue(api.contains("String gone(String who)"), api);
        assertEquals(List.of(repository), compiled, "the build runs from the folder given, its library with it");
        assertEquals(1, exit, "what was put back stays open");
    }

    private static boolean ruled(Path module) {
        return Files.exists(module.resolve("src/main/java/p/plugin/Migrations.java"));
    }

    /** A plugin module of {@code api}, compiled, its pom declaring it on disk and in its classes. */
    private static void project(Path module, String api) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assumeTrue(javac != null, "no javac in this JRE");
        Path sources = module.resolve("src/main/java");
        Files.createDirectories(sources.resolve("p/plugin"));
        Files.writeString(sources.resolve("p/Api.java"), api);
        Files.writeString(sources.resolve("p/plugin/GoodPlugin.java"), PLUGIN);
        String pom = "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0</modelVersion>"
                + "<groupId>com.example</groupId><artifactId>good-plugin</artifactId><version>0.1.0</version>"
                + "<name>Good</name><properties><botmaker.plugin>p.plugin.GoodPlugin</botmaker.plugin></properties>"
                + "</project>";
        Files.writeString(module.resolve("pom.xml"), pom);
        Path classes = module.resolve("target/classes");
        Path carried = classes.resolve("META-INF/maven/com.example/good-plugin/pom.xml");
        Files.createDirectories(carried.getParent());
        Files.writeString(carried, pom);
        assertEquals(0, javac.run(null, null, null, "-proc:none", "-nowarn", "-cp",
                System.getProperty("java.class.path"), "-d", classes.toString(),
                sources.resolve("p/Api.java").toString(), sources.resolve("p/plugin/GoodPlugin.java").toString()));
    }
}
