// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.validate.Check;
import com.botmaker.cli.validate.CheckResult;
import com.botmaker.cli.validate.PluginSubject;
import com.botmaker.cli.validate.PluginValidator;
import com.botmaker.cli.validate.Status;
import com.botmaker.plugin.host.LoadedPlugin;
import com.botmaker.plugin.host.PluginCoordinate;
import com.botmaker.plugin.host.PluginLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * <b>A plugin that is not the SDK, made by {@code botmaker plugin new} and validated exactly as a submitted
 * one would be.</b>
 *
 * <p>The example plugin compiles and passes its own tests in {@code botmaker-plugin-archetype}; what only this
 * test sees is the copy. A rename that misses one spelling of the package, the id or the name leaves a project
 * that does not compile, or one that loads as the example. So the bundled template is written under another
 * name, compiled with {@code javac} against this JVM's classpath plus the toolkit's classes, loaded through the
 * real {@link PluginLoader} and run through every check the registry runs.
 *
 * <p>It replaced {@code ArchetypeSkeletonTest} (2026-09-06), which did Velocity's substitution by hand over
 * the archetype's text and found, on the day it was written, that the skeleton no longer compiled.
 */
class PluginTemplateTest {

    private static final String PACKAGE = "com.acme.demo";
    /** With a quote, so the name is written as a Java string rather than pasted into one. */
    private static final String PLUGIN_NAME = "Demo \"Plugin\"";

    private static PluginTemplate.Answers answers(Optional<String> parent) {
        return answers(parent, false);
    }

    private static PluginTemplate.Answers answers(Optional<String> parent, boolean minimal) {
        return new PluginTemplate.Answers("com.acme", "demo-plugin", "0.1.0-SNAPSHOT", PACKAGE,
                PLUGIN_NAME, PluginNewCommand.classPrefix("demo-plugin"), minimal, parent);
    }

    @Test
    void the_copy_is_renamed_everywhere(@TempDir Path work) throws IOException {
        Path project = work.resolve("demo-plugin");
        PluginTemplate.Made made;
        try (InputStream template = PluginTemplate.bundled()) {
            made = PluginTemplate.write(template, project, answers(Optional.of("v0.1.0")));
        }
        assertEquals("v0.1.0", made.parentVersion());
        assertEquals("com.acme.demo.plugin.DemoPlugin", made.pluginClass());
        assertEquals("com.acme.demo-plugin:demo-plugin", made.coordinate());

        assertTrue(Files.isRegularFile(project.resolve(".gitignore")), "the .gitignore lost its dot");
        assertTrue(Files.isRegularFile(project.resolve("README.md")));
        assertTrue(Files.readString(project.resolve("CHANGELOG.md")).contains("## [Unreleased]"),
                "the starter changelog, not the archetype's own");
        assertTrue(Files.readString(project.resolve("CHANGELOG.md")).contains("botmaker plugin new"));
        byte[] icon = Files.readAllBytes(project.resolve("icon.png"));
        assertEquals("PNG", new String(icon, 1, 3, StandardCharsets.US_ASCII), "the icon was copied as bytes");
        Path plugin = project.resolve("demo-plugin");
        assertTrue(Files.isRegularFile(plugin.resolve("src/main/java/com/acme/demo/plugin/DemoPlugin.java")));
        assertTrue(Files.isRegularFile(plugin.resolve("src/main/java/com/acme/demo/plugin/types/DemoTypes.java")));
        assertTrue(Files.isRegularFile(plugin.resolve("src/test/java/com/acme/demo/plugin/DemoPluginTest.java")));
        assertTrue(Files.isRegularFile(project.resolve("demo/src/main/java/com/acme/demo/api/DemoApi.java")),
                "the library is the module named less -plugin");
        assertFalse(Files.exists(project.resolve("greeter")), "the example's library folder reached the copy");
        assertFalse(Files.exists(project.resolve("minimal")), "the --minimal variant reached a full copy");
        for (Path file : files(project)) {
            if (file.toString().endsWith(".png")) continue;
            String text = Files.readString(file);
            assertFalse(text.contains(PluginTemplate.PACKAGE), file + " still names the example's package");
            assertFalse(text.contains(PluginTemplate.NAME), file + " still names the example plugin");
            assertFalse(text.contains("botmaker plugin new:"), file + " kept a template region's marker");
            assertFalse(text.matches("(?s).*\\bExample[A-Z].*"), file + " still names an example class");
            assertFalse(file.getFileName().toString().startsWith("Example"), file + " kept the example's name");
        }

        String pom = Files.readString(project.resolve("pom.xml"));
        assertTrue(pom.contains("<groupId>com.acme</groupId>\n    <artifactId>demo-plugin</artifactId>"), pom);
        assertTrue(pom.contains("<module>demo</module>\n        <module>demo-plugin</module>"), pom);
        assertFalse(pom.contains("botmaker-plugin-archetype"), pom);
        assertFalse(pom.contains("greeter"), pom);
        assertFalse(pom.contains("maven-assembly-plugin"), "the template's own build reached the copy");
        // On the parent at the version asked for, found from the repository: a new plugin has no umbrella beside it.
        assertTrue(pom.matches("(?s).*<parent>\\s*<groupId>com.github.BotMakerDev</groupId>\\s*"
                + "<artifactId>botmaker-plugin-parent</artifactId>\\s*<version>v0.1.0</version>\\s*"
                + "<relativePath/>\\s*</parent>.*"), pom);
        assertFalse(pom.contains("<botmaker.studioapi.version>"), "the parent pins the contract: " + pom);

        String repository = "<parent>\n        <groupId>com.acme</groupId>\n        <artifactId>demo-plugin</artifactId>"
                + "\n        <version>0.1.0-SNAPSHOT</version>\n    </parent>";
        String library = Files.readString(project.resolve("demo/pom.xml"));
        assertTrue(library.contains(repository), library);
        assertTrue(library.contains("<groupId>com.acme.demo-plugin</groupId>\n    <artifactId>demo</artifactId>"),
                library);
        assertFalse(library.contains("botmaker.plugin"), "the library is no plugin: " + library);

        String pluginPom = Files.readString(plugin.resolve("pom.xml"));
        assertTrue(pluginPom.contains(repository), pluginPom);
        assertTrue(pluginPom.contains("<groupId>com.acme.demo-plugin</groupId>\n    <artifactId>demo-plugin</artifactId>"),
                pluginPom);
        assertTrue(pluginPom.contains("<name>Demo \"Plugin\"</name>"), pluginPom);
        assertTrue(pluginPom.contains("<artifactId>demo</artifactId>\n            <version>${project.version}</version>"),
                "the plugin depends on its library: " + pluginPom);
        assertFalse(pluginPom.contains("greeter"), pluginPom);
        assertTrue(pluginPom.contains("<botmaker.plugin>com.acme.demo.plugin.DemoPlugin</botmaker.plugin>"),
                "the pom names the renamed class: " + pluginPom);
    }

    @Test
    void the_modules_are_named_from_the_repository() {
        PluginTemplate.Answers plain = new PluginTemplate.Answers("com.acme", "discord-notifier", "0.1.0", PACKAGE,
                "Discord", "Discord", false, Optional.empty());
        assertEquals("discord-notifier", plain.library());
        assertEquals("discord-notifier-plugin", plain.plugin());
        assertEquals("com.acme.discord-notifier", plain.moduleGroup());
        assertEquals("demo", answers(Optional.empty()).library());
    }

    /** {@code --minimal}: the plugin class and its test in place of the example, the pom and the files kept. */
    @Test
    void a_minimal_copy_has_no_example(@TempDir Path work) throws IOException {
        Path project = work.resolve("demo-plugin");
        try (InputStream template = PluginTemplate.bundled()) {
            PluginTemplate.write(template, project, answers(Optional.empty(), true));
        }
        List<String> sources = files(project).stream()
                .map(f -> project.relativize(f).toString().replace(File.separatorChar, '/'))
                .filter(f -> f.contains("/src/")).sorted().toList();
        assertEquals(List.of("demo-plugin/src/main/java/com/acme/demo/plugin/DemoPlugin.java",
                "demo-plugin/src/test/java/com/acme/demo/plugin/DemoPluginTest.java",
                "demo/src/main/java/com/acme/demo/api/package-info.java"), sources);
        assertTrue(Files.readString(project.resolve("README.md")).contains("--minimal"), "the minimal README");
        for (String kept : List.of("pom.xml", "demo/pom.xml", "demo-plugin/pom.xml", "CHANGELOG.md", "icon.png",
                "DECLARE.md", ".gitignore")) {
            assertTrue(Files.isRegularFile(project.resolve(kept)), kept);
        }
        assertFalse(Files.exists(project.resolve("minimal")));
    }

    @Test
    void the_copy_compiles_loads_and_passes_every_check(@TempDir Path work) throws IOException {
        CheckResult types = compileLoadAndValidate(work, false);
        // The example's one type is what an author copies, so it has to be the round-tripping kind.
        assertEquals(Status.PASS, types.status(), types::toString);
        assertTrue(types.detail().getFirst().contains("1 round-tripped"), types.detail()::toString);
    }

    @Test
    void the_minimal_copy_compiles_loads_and_passes_every_check(@TempDir Path work) throws IOException {
        compileLoadAndValidate(work, true);
    }

    @Test
    void the_classes_are_named_after_the_artifact() {
        assertEquals("DiscordNotifier", PluginNewCommand.classPrefix("discord-notifier"));
        assertEquals("Demo", PluginNewCommand.classPrefix("demo-plugin"));
        assertEquals("Plugin", PluginNewCommand.classPrefix("plugin"));
        assertEquals("My2fa", PluginNewCommand.classPrefix("2fa"));
    }

    /** Writes the template, compiles it and its test, loads it and validates it; the types check's result. */
    private static CheckResult compileLoadAndValidate(Path work, boolean minimal) throws IOException {
        Path toolkitClasses = Path.of("..", "botmaker-plugin-toolkit", "target", "classes");
        assumeTrue(Files.isDirectory(toolkitClasses),
                "botmaker-plugin-toolkit is not built; run the reactor rather than this module alone");
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assumeTrue(javac != null, "no javac in this JRE");

        Path project = work.resolve("demo-plugin");
        try (InputStream template = PluginTemplate.bundled()) {
            PluginTemplate.write(template, project, answers(Optional.empty(), minimal));
        }
        // target/classes: the loader reads the module's pom two levels up, as `plugin validate` does.
        Path module = project.resolve("demo-plugin");
        Path libraryClasses = Files.createDirectories(project.resolve("demo/target/classes"));
        Path classes = Files.createDirectories(module.resolve("target/classes"));

        // ---- it compiles, the library first -----------------------------------------------------------
        String base = System.getProperty("java.class.path") + File.pathSeparator + toolkitClasses;
        assertEquals(0, javac(javac, base, libraryClasses, project.resolve("demo/src/main/java")),
                "the example library, renamed, no longer compiles against this contract");
        String classpath = base + File.pathSeparator + libraryClasses;
        assertEquals(0, javac(javac, classpath, classes, module.resolve("src/main/java")),
                "the example plugin, renamed, no longer compiles against this toolkit");

        // ---- and so does its test, the first thing an author runs ------------------------------------
        // Compiled, not run: running it wants a JUnit launcher, and the example's own build runs it.
        Path testClasses = Files.createDirectories(module.resolve("target/test-classes"));
        assertEquals(0, javac(javac, classpath + File.pathSeparator + classes, testClasses,
                module.resolve("src/test/java")), "the example's own test, renamed, no longer compiles");

        // ---- a host loads it --------------------------------------------------------------------------
        List<Path> pluginClasspath = List.of(classes, libraryClasses, toolkitClasses);
        try (PluginLoader loaded = PluginLoader.open(pluginClasspath.stream().map(Path::toString).toList())) {
            assertNotNull(loaded, "PluginLoader found no plugin on the copy's own classpath");
            assertEquals(1, loaded.plugins().size());
            LoadedPlugin plugin = loaded.plugins().getFirst();
            assertEquals(new PluginCoordinate("com.acme.demo-plugin", "demo-plugin"), plugin.coordinate());
            assertEquals(PLUGIN_NAME, plugin.name());
        }

        // ---- and the gate that decides a pull request passes it ---------------------------------------
        List<CheckResult> results = PluginValidator.validate(
                PluginSubject.local(pluginClasspath, module.resolve("pom.xml")));

        assertTrue(PluginValidator.passed(results), () -> "a freshly made plugin fails the registry's own gate: "
                + results.stream().filter(CheckResult::failed).map(r -> r.check().id() + " " + r.detail()).toList());
        // Every check ran on something rather than skipping: a green run of skips proves nothing.
        assertEquals(Check.values().length, results.size(), "a check was not run at all");
        if (!minimal) {
            // Its one managed value, level 3 of the example.
            CheckResult managed = results.stream().filter(r -> r.check() == Check.MANAGED).findFirst().orElseThrow();
            assertEquals(Status.PASS, managed.status(), managed::toString);
            assertTrue(managed.detail().getFirst().startsWith("1 managed value"), managed.detail()::toString);
        }
        return results.stream().filter(r -> r.check() == Check.TYPES).findFirst().orElseThrow();
    }

    /** A template that lost an anchor is refused, not copied half-renamed. */
    @Test
    void a_template_without_its_anchors_is_refused(@TempDir Path work) throws IOException {
        String source = "greeter-plugin/src/main/java/com/example/greetings/plugin/ExamplePlugin.java";
        String plugin = "package com.example.greetings.plugin;\nclass ExamplePlugin { }\n";
        String region = "    <!-- botmaker plugin new: %s -->\n    <x/>\n    <!-- /botmaker plugin new -->\n";
        String pom = "<project>\n    <parent>\n        <groupId>com.github.BotMakerDev</groupId>\n"
                + "        <artifactId>botmaker-plugin-parent</artifactId>\n        <version>1</version>\n"
                + "    </parent>\n" + region.formatted("coordinates") + region.formatted("modules") + "</project>\n";
        String library = "<project>\n" + region.formatted("coordinates") + "</project>\n";
        String pluginPom = "<project>\n" + region.formatted("coordinates") + "    <properties>\n"
                + "        <botmaker.plugin>com.example.greetings.plugin.ExamplePlugin</botmaker.plugin>\n"
                + "    </properties>\n" + region.formatted("library") + "</project>\n";

        IllegalStateException noDrop = assertThrows(IllegalStateException.class, () -> PluginTemplate.write(
                zip("pom.xml", pom, "greeter/pom.xml", library, "greeter-plugin/pom.xml", pluginPom, source, plugin),
                work.resolve("a"), answers(Optional.empty())));
        assertTrue(noDrop.getMessage().contains("no region marked drop"), noDrop.getMessage());

        String complete = pom.replace("</project>", region.formatted("drop") + "</project>");
        IllegalStateException noLibrary = assertThrows(IllegalStateException.class, () -> PluginTemplate.write(
                zip("pom.xml", complete, "greeter/pom.xml", library, "greeter-plugin/pom.xml",
                        pluginPom.replace(region.formatted("library"), ""), source, plugin),
                work.resolve("b"), answers(Optional.empty())));
        assertTrue(noLibrary.getMessage().contains("greeter-plugin/pom.xml has no region marked library"),
                noLibrary.getMessage());

        IllegalStateException noClass = assertThrows(IllegalStateException.class, () -> PluginTemplate.write(
                zip("pom.xml", complete, "greeter/pom.xml", library, "greeter-plugin/pom.xml",
                        pluginPom.replaceAll("\\s*<botmaker\\.plugin>.*</botmaker\\.plugin>", ""), source, plugin),
                work.resolve("c"), answers(Optional.empty())));
        assertTrue(noClass.getMessage().contains("sets no botmaker.plugin"), noClass.getMessage());

        IllegalStateException elsewhere = assertThrows(IllegalStateException.class, () -> PluginTemplate.write(
                zip("pom.xml", complete, "greeter/pom.xml", library, "greeter-plugin/pom.xml",
                        pluginPom.replace("com.example.greetings.plugin.ExamplePlugin", "org.other.Plugin"),
                        source, plugin),
                work.resolve("d"), answers(Optional.empty())));
        assertTrue(elsewhere.getMessage().contains("is not in com.example.greetings"), elsewhere.getMessage());

        IllegalStateException noModule = assertThrows(IllegalStateException.class, () -> PluginTemplate.write(
                zip("pom.xml", complete, "greeter-plugin/pom.xml", pluginPom, source, plugin),
                work.resolve("e"), answers(Optional.empty())));
        assertTrue(noModule.getMessage().contains("no greeter/pom.xml"), noModule.getMessage());
    }

    @Test
    void a_package_that_is_not_java_is_refused() {
        assertThrows(IllegalArgumentException.class, () -> new PluginTemplate.Answers("com.acme", "2fa",
                "0.1.0", "com.acme.2fa", "2FA", "My2fa", false, Optional.empty()));
    }

    @Test
    void a_name_that_is_no_repository_name_is_refused() {
        for (String name : new String[]{"my plugin", "sub/thing", "..", ""}) {
            assertThrows(IllegalArgumentException.class, () -> new PluginTemplate.Answers("com.acme", name,
                    "0.1.0", PACKAGE, "Discord", "Discord", false, Optional.empty()), name);
        }
    }

    @Test
    void a_class_prefix_that_is_not_a_class_name_is_refused() {
        for (String prefix : new String[]{"", "demo", "Two Words", "My-Plugin"}) {
            assertThrows(IllegalArgumentException.class, () -> new PluginTemplate.Answers("com.acme", "demo",
                    "0.1.0", PACKAGE, "Demo", prefix, false, Optional.empty()), prefix);
        }
    }

    /** The name lands in string literals and a Javadoc comment. */
    @Test
    void a_name_that_would_break_the_source_is_refused() {
        for (String name : new String[]{"Two\nLines", "Ends */ here"}) {
            assertThrows(IllegalArgumentException.class, () -> new PluginTemplate.Answers("com.acme", "demo",
                    "0.1.0", PACKAGE, name, "Demo", false, Optional.empty()), name);
        }
    }

    private static int javac(JavaCompiler javac, String classpath, Path out, Path sources) throws IOException {
        // -parameters as botmaker-plugin-parent compiles: the example's writtenAs(Greeting::to) reads its names.
        List<String> arguments = new ArrayList<>(List.of("-parameters", "-cp", classpath, "-d", out.toString()));
        files(sources).stream().filter(p -> p.toString().endsWith(".java")).map(Path::toString)
                .forEach(arguments::add);
        return javac.run(null, null, null, arguments.toArray(String[]::new));
    }

    private static List<Path> files(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).toList();
        }
    }

    private static InputStream zip(String... namesAndTexts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < namesAndTexts.length; i += 2) {
                zip.putNextEntry(new ZipEntry(namesAndTexts[i]));
                zip.write(namesAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return new ByteArrayInputStream(bytes.toByteArray());
    }
}
