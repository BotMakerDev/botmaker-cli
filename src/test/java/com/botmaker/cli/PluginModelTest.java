// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.PluginModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The engine's model on real plugins: the example {@code plugin new} writes, compiled library and read sources, and
 * the SDK of the umbrella checkout when it is built.
 */
class PluginModelTest {

    private static final Path TOOLKIT = Path.of("..", "botmaker-plugin-toolkit", "target", "classes");

    @Test
    void the_example_plugin_has_no_gap(@TempDir Path work) throws IOException {
        Example example = Example.write(work);

        List<Gap> gaps = example.model().gaps();

        assertEquals(List.of(), gaps);
    }

    @Test
    void a_removed_shape_is_its_gap(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        Path types = files(example.module().resolve("src/main/java")).stream()
                .filter(p -> read(p).contains(".writtenAs(Greeting::to)")).findFirst().orElseThrow();
        Files.writeString(types, read(types).replace(".writtenAs(Greeting::to)", ""));

        List<Gap> gaps = example.model().gaps();

        assertEquals(1, gaps.size(), gaps::toString);
        Gap gap = gaps.getFirst();
        assertEquals(GapKind.UNSHAPED_FACTORY, gap.kind());
        assertEquals("to", gap.member().name());
        assertTrue(gap.member().owner().endsWith(".Greeting"), gap::toString);
    }

    @Test
    void a_dismissed_gap_is_not_reported(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        Gap gap = removeShape(example);
        Path check = example.module().resolve(CheckFile.PATH);
        Files.createDirectories(check.getParent());
        Files.writeString(check, "# kept by hand\n\n" + gap.member() + " the host writes it by its constructor\n");

        CheckFile.Result result = CheckFile.read(example.module()).apply(example.model());

        assertEquals(List.of(), result.gaps());
        assertEquals(List.of(), result.findings());
        assertTrue(result.clean());
        assertEquals(List.of("No gap."), PluginCheckCommand.text(result));
    }

    @Test
    void a_stale_dismissal_is_a_finding(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        Gap gap = removeShape(example);
        CheckFile file = CheckFile.parse(List.of("com.acme.demo.Gone#to()V it was renamed", gap.member().toString()));

        CheckFile.Result result = file.apply(example.model());

        assertEquals(List.of(gap), result.gaps());
        assertEquals(List.of(1, 2), result.findings().stream().map(f -> f.line().number()).toList());
        assertTrue(result.findings().get(0).why().contains("no member"), result::toString);
        assertTrue(result.findings().get(1).why().contains("no reason"), result::toString);
        List<String> text = PluginCheckCommand.text(result);
        assertEquals(GapKind.UNSHAPED_FACTORY.displayName() + " (1)", text.getFirst());
        assertTrue(text.getLast().startsWith("1 gap(s), 2 stale dismissal(s)."), text::toString);
        String json = PluginCheckCommand.json(result);
        assertTrue(json.contains("\"kind\":\"" + GapKind.UNSHAPED_FACTORY.id() + "\""), json);
        assertTrue(json.contains("\"line\":1"), json);
    }

    /** The example with {@code .writtenAs(Greeting::to)} removed, and the one gap that leaves. */
    private static Gap removeShape(Example example) throws IOException {
        Path types = files(example.module().resolve("src/main/java")).stream()
                .filter(p -> read(p).contains(".writtenAs(Greeting::to)")).findFirst().orElseThrow();
        Files.writeString(types, read(types).replace(".writtenAs(Greeting::to)", ""));
        List<Gap> gaps = example.model().gaps();
        assertEquals(1, gaps.size(), gaps::toString);
        return gaps.getFirst();
    }

    /**
     * The SDK, read as {@code plugin check} will: its counts stay within the spike's untouched column (22 factories,
     * 66 chain steps, 2026-12-19), the factories of declared types only called aside.
     */
    @Test
    void the_sdk_gaps_stay_within_the_spike(@TempDir Path work) {
        Path sdk = Path.of("..", "botmaker-sdk");
        Path library = sdk.resolve("sdk/target/classes");
        assumeTrue(Files.isDirectory(library) && Files.isDirectory(TOOLKIT),
                "the SDK is not built in this checkout; run it in the umbrella");
        List<Path> classpath = new ArrayList<>(base());
        Stream.of("botmaker-shared", "botmaker-session", "botmaker-bot-api", "botmaker-plugin-basics/basics-plugin")
                .map(m -> Path.of("..", m, "target", "classes")).filter(Files::isDirectory).forEach(classpath::add);
        classpath.add(TOOLKIT);

        List<Gap> gaps = PluginModel.read(sdk.resolve("sdk-plugin"), library, classpath).gaps();

        Map<GapKind, Long> counts = gaps.stream().collect(Collectors.groupingBy(Gap::kind, Collectors.counting()));
        System.out.println("SDK gaps " + counts);
        long builders = counts.getOrDefault(GapKind.UNSHAPED_BUILDER, 0L);
        assertTrue(builders > 0 && builders <= 66, counts::toString);
        long undeclaredFactories = gaps.stream().filter(g -> g.kind() == GapKind.UNSHAPED_FACTORY
                && g.why().contains("neither")).count();
        assertTrue(undeclaredFactories <= 22, counts::toString);
    }

    /** The example written by {@code plugin new}'s template, its library compiled. */
    private record Example(Path module, Path library) {

        static Example write(Path work) throws IOException {
            assumeTrue(Files.isDirectory(TOOLKIT),
                    "botmaker-plugin-toolkit is not built; run the reactor rather than this module alone");
            JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
            assumeTrue(javac != null, "no javac in this JRE");
            Path project = work.resolve("demo-plugin");
            try (InputStream template = PluginTemplate.bundled()) {
                PluginTemplate.write(template, project, new PluginTemplate.Answers("com.acme", "demo-plugin",
                        "0.1.0-SNAPSHOT", "com.acme.demo", "Demo", PluginNewCommand.classPrefix("demo-plugin"),
                        false, Optional.empty()));
            }
            Path library = Files.createDirectories(project.resolve("demo/target/classes"));
            List<String> arguments = new ArrayList<>(List.of("-parameters", "-cp",
                    System.getProperty("java.class.path") + File.pathSeparator + TOOLKIT, "-d", library.toString()));
            files(project.resolve("demo/src/main/java")).stream().map(Path::toString).forEach(arguments::add);
            assertEquals(0, javac.run(null, null, null, arguments.toArray(String[]::new)));
            return new Example(project.resolve("demo-plugin"), library);
        }

        PluginModel model() {
            List<Path> classpath = new ArrayList<>(base());
            classpath.add(TOOLKIT);
            return PluginModel.read(module, library, classpath);
        }
    }

    private static List<Path> base() {
        return Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator)).map(Path::of).toList();
    }

    private static List<Path> files(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
