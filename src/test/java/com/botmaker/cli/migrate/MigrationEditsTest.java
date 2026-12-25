// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.migrate;

import com.botmaker.cli.validate.LastRelease;
import com.botmaker.cli.validate.Owed;
import com.botmaker.cli.validate.PluginSubject;
import com.botmaker.plugin.api.meta.Migrate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link Owed} and {@link MigrationEdits} on a fixture plugin compiled by javac: each state listed, and each edit made,
 * through the trees, on real sources.
 */
class MigrationEditsTest {

    private static final String PLUGIN = """
            package p.plugin;
            public final class GoodPlugin {}
            """;

    private static final String RULES = """
            package p.plugin;
            import com.botmaker.plugin.api.meta.Migrate;
            import p.Api;
            final class Migrations {
                private Migrations() {}
                @Migrate(Api.class) static String ruled(String who) { return Api.greet(who); }
            }
            """;

    private static final String HELPER = """
            package p;
            public final class Helper { public static String twice(String who) { return who + who; } }
            """;

    /** The last release: {@code gone} undeprecated, {@code echo} using {@link #HELPER}, which this build lacks. */
    private static final String LAST_API = """
            package p;
            import java.util.List;
            public final class Api {
                public static String greet(String who) { return "Hello, " + who; }
                public static List<String> gone(List<String> who) { return who; }
                public static String echo(String who) { return Helper.twice(who); }
            }
            """;

    /** This build: one element deprecated in each way, and two of the last release's gone. */
    private static final String API = """
            package p;
            import com.botmaker.plugin.api.meta.Migrate;
            import java.util.Map;
            public final class Api {
                private static String said(String who) { return who; }
                public static String greet(String who) { return "Hello, " + who; }
                @Deprecated(forRemoval = true) public static String hi(String who) { return greet(who); }
                @Deprecated(forRemoval = true) public static String ruled(String who) { return said(who); }
                @Deprecated(forRemoval = true) @Migrate.Dropped("nothing") public static void quiet() { }
                @Deprecated(forRemoval = true) public static Map<String, Integer> open(Map<String, Integer> m) {
                    said("two statements, no rule");
                    return m;
                }
            }
            """;

    @Test
    void eachStateIsListed(@TempDir Path dir) throws IOException {
        Owed owed = Owed.of(plugin(dir, Map.of("p/Api.java", API, "p/plugin/Migrations.java", RULES)));
        Map<String, Owed.State> states = owed.items().stream()
                .collect(Collectors.toMap(Owed.Item::display, Owed.Item::state));
        assertEquals(Map.of(
                "p.Api#hi(String)", Owed.State.OWN_BODY,
                "p.Api#ruled(String)", Owed.State.RULE,
                "p.Api#quiet()", Owed.State.DROPPED,
                "p.Api#open(Map)", Owed.State.OPEN,
                "p.Api#gone(List)", Owed.State.OPEN,
                "p.Api#echo(String)", Owed.State.OPEN,
                "p.Helper", Owed.State.OPEN), states, owed::toString);
        assertFalse(item(owed, "p.Helper").restorable(), "a whole type is never restored");
        Owed.Item gone = item(owed, "p.Api#gone(List)");
        assertTrue(gone.gone() && gone.restorable(), gone::toString);
        assertTrue(gone.why().contains("v0.1.0 did not deprecate it"), gone::toString);
        assertTrue(owed.anyOpen());
    }

    /** The old form beside the new one would not compile: it is listed as changed, and not offered to be put back. */
    @Test
    void aMemberChangedIsListedWithItsChange(@TempDir Path dir) throws IOException {
        String changed = API.replace("public static String greet(String who) { return \"Hello, \" + who; }",
                "public String greet(String who) { return \"Hello, \" + who; }")
                .replace("return greet(who);", "return said(who);");
        Owed.Item item = item(Owed.of(plugin(dir, Map.of("p/Api.java", changed))), "p.Api#greet(String)");
        assertTrue(item.gone() && item.open() && !item.restorable(), item::toString);
        assertEquals("is no longer static", item.change());
    }

    @Test
    void aRuleIsWrittenIntoANewMigrationsClassWithItsImports(@TempDir Path dir) throws IOException {
        Owed owed = Owed.of(plugin(dir, Map.of("p/Api.java", API)));
        Path file = MigrationEdits.writeRule(root(dir), owed.pluginClass(), item(owed, "p.Api#open(Map)"));
        assertEquals(root(dir).resolve("p/plugin/Migrations.java"), file);
        String text = Files.readString(file);
        assertTrue(text.contains("package p.plugin;"), text);
        assertTrue(text.contains("import com.botmaker.plugin.api.meta.Migrate;"), text);
        assertTrue(text.contains("import p.Api;"), text);
        assertTrue(text.contains("import java.util.Map;"), text);
        assertTrue(text.contains("@Migrate(value = Api.class)"), text);
        assertTrue(text.contains("static Map<String,Integer> open(Map<String,Integer> m)")
                || text.contains("static Map<String, Integer> open(Map<String, Integer> m)"), text);

        // Its body filled, the plugin compiles and the element counts as ruled.
        Files.writeString(file, text.replaceFirst("\\{\\s*}\\s*}\\s*$", "{ return m; } }"));
        Owed after = Owed.of(compiled(dir));
        assertEquals(Owed.State.RULE, item(after, "p.Api#open(Map)").state(), after::toString);
    }

    @Test
    void aSecondRuleOfOneSignatureIsRenamedOrRefused(@TempDir Path dir) throws IOException {
        String api = API.replace("public final class Api {", """
                public final class Api {
                    public Api() { }
                    @Deprecated(forRemoval = true) public Api(String name) { }
                """);
        Owed owed = Owed.of(plugin(dir, Map.of("p/Api.java", api)));
        Owed.Item made = item(owed, "new p.Api(String)");
        MigrationEdits.writeRule(root(dir), owed.pluginClass(), made);
        Path file = MigrationEdits.writeRule(root(dir), owed.pluginClass(), made);
        String text = Files.readString(file);
        assertTrue(text.contains("made(String name)") && text.contains("made2(String name)"), text);

        Owed.Item open = item(owed, "p.Api#open(Map)");
        MigrationEdits.writeRule(root(dir), owed.pluginClass(), open);
        String once = Files.readString(file);
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> MigrationEdits.writeRule(root(dir), owed.pluginClass(), open));
        assertEquals(once, Files.readString(file));
    }

    @Test
    void aDropMarksTheElementAndCompiles(@TempDir Path dir) throws IOException {
        Owed owed = Owed.of(plugin(dir, Map.of("p/Api.java", API)));
        Path file = MigrationEdits.drop(root(dir), item(owed, "p.Api#open(Map)"), "maps are gone");
        assertTrue(Files.readString(file).contains("@Migrate.Dropped(\"maps are gone\")"), file::toString);
        Owed after = Owed.of(compiled(dir));
        assertEquals(Owed.State.DROPPED, item(after, "p.Api#open(Map)").state(), after::toString);
    }

    @Test
    void aMemberRemovedTooEarlyIsPutBackDeprecated(@TempDir Path dir) throws IOException {
        Owed owed = Owed.of(plugin(dir, Map.of("p/Api.java", API)));
        MigrationEdits.Restored done = MigrationEdits.restore(root(dir), item(owed, "p.Api#gone(List)"),
                owed.lastSources(), () -> compiles(dir));
        assertTrue(done.kept(), done::toString);
        String text = Files.readString(done.file());
        assertTrue(text.contains("@Deprecated(forRemoval = true)"), text);
        assertTrue(text.contains("import java.util.List;"), text);
        Owed after = Owed.of(compiled(dir));
        Owed.Item back = item(after, "p.Api#gone(List)");
        // Back and deprecated: its body, the identity, is its own rule.
        assertFalse(back.gone(), after::toString);
        assertEquals(Owed.State.OWN_BODY, back.state(), after::toString);
    }

    @Test
    void aRestoreThatDoesNotCompileIsUndone(@TempDir Path dir) throws IOException {
        Owed owed = Owed.of(plugin(dir, Map.of("p/Api.java", API)));
        Path api = root(dir).resolve("p/Api.java");
        String before = Files.readString(api);
        MigrationEdits.Restored done = MigrationEdits.restore(root(dir), item(owed, "p.Api#echo(String)"),
                owed.lastSources(), () -> compiles(dir));
        assertFalse(done.kept(), done::toString);
        assertEquals(before, Files.readString(api));
    }

    @Test
    void aWholeTypeIsNeverRestored(@TempDir Path dir) throws IOException {
        Owed owed = Owed.of(plugin(dir, Map.of("p/Api.java", API)));
        Owed.Item type = new Owed.Item(Migrate.Kind.TYPE, "p.Helper", "", List.of(), "p.Helper", true, "",
                Owed.State.OPEN, "", null, null, false);
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> MigrationEdits.restore(root(dir), type, owed.lastSources(), () -> true)).getMessage()
                .contains("never restored"));
    }

    // ---------------------------------------------------------------------------------------------

    private static Owed.Item item(Owed owed, String display) {
        return owed.items().stream().filter(each -> each.display().equals(display)).findFirst().orElseThrow(
                () -> new AssertionError(display + " not in " + owed.items()));
    }

    private static Path root(Path dir) {
        return dir.resolve("now/src/main/java");
    }

    /** This build from {@code sources}, after a last release of {@link #LAST_API} and {@link #HELPER}. */
    private static PluginSubject plugin(Path dir, Map<String, String> sources) throws IOException {
        Path old = dir.resolve("old");
        write(old, Map.of("p/Api.java", LAST_API, "p/Helper.java", HELPER, "p/plugin/GoodPlugin.java", PLUGIN));
        assertTrue(javac(old), "the last release does not compile");
        declare(old.resolve("target/classes"));
        Map<String, String> now = new java.util.HashMap<>(sources);
        now.put("p/plugin/GoodPlugin.java", PLUGIN);
        write(dir.resolve("now"), now);
        Files.writeString(dir.resolve("now/pom.xml"), "<project/>");
        PluginSubject subject = compiled(dir);
        return subject.after(LastRelease.of("v0.1.0", old.resolve("target/classes"), old.resolve("src/main/java")));
    }

    /** The build under {@code now}, compiled again, after the same last release. */
    private static PluginSubject compiled(Path dir) throws IOException {
        Path now = dir.resolve("now");
        assertTrue(javac(now), "the build does not compile");
        declare(now.resolve("target/classes"));
        PluginSubject subject = PluginSubject.local(List.of(now.resolve("target/classes")), now.resolve("pom.xml"));
        Path old = dir.resolve("old");
        return Files.isDirectory(old.resolve("target/classes"))
                ? subject.after(LastRelease.of("v0.1.0", old.resolve("target/classes"), old.resolve("src/main/java")))
                : subject;
    }

    private static boolean compiles(Path dir) {
        try {
            return javac(dir.resolve("now"));
        } catch (IOException e) {
            return false;
        }
    }

    private static void write(Path project, Map<String, String> sources) throws IOException {
        for (Map.Entry<String, String> each : sources.entrySet()) {
            Path file = project.resolve("src/main/java").resolve(each.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, each.getValue());
        }
    }

    /** Compiles {@code project}'s sources into a fresh {@code target/classes}; whether javac succeeded. */
    private static boolean javac(Path project) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assumeTrue(javac != null, "no javac in this JRE");
        Path classes = project.resolve("target/classes");
        if (Files.exists(classes)) {
            try (Stream<Path> files = Files.walk(classes)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
        Files.createDirectories(classes);
        List<String> argv = new ArrayList<>(List.of("-proc:none", "-nowarn", "-cp",
                System.getProperty("java.class.path"), "-d", classes.toString()));
        try (Stream<Path> files = Files.walk(project.resolve("src/main/java"))) {
            files.filter(f -> f.toString().endsWith(".java")).forEach(f -> argv.add(f.toString()));
        }
        return javac.run(null, null, null, argv.toArray(String[]::new)) == 0;
    }

    /** The pom a plugin's jar carries, declaring {@code p.plugin.GoodPlugin}. */
    private static void declare(Path classes) throws IOException {
        Path pom = classes.resolve("META-INF/maven/com.example/good/pom.xml");
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0"
                + "</modelVersion><groupId>com.example</groupId><artifactId>good</artifactId><version>0.1.0</version>"
                + "<name>Good</name><properties><botmaker.plugin>p.plugin.GoodPlugin</botmaker.plugin></properties>"
                + "</project>");
    }
}
