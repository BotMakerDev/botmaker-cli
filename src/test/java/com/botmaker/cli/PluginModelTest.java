// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.EditStage;
import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueEdits;
import com.botmaker.cli.engine.PluginModel;
import com.botmaker.cli.engine.Point;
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
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        assertEquals(List.of("No gap."), PluginEngine.text(result));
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
        List<String> text = PluginEngine.text(result);
        assertEquals(GapKind.UNSHAPED_FACTORY.displayName() + " (1)", text.getFirst());
        assertTrue(text.getLast().startsWith("1 gap(s), 2 stale dismissal(s)."), text::toString);
        String json = PluginCheckCommand.json(result, "");
        assertTrue(json.contains("\"kind\":\"" + GapKind.UNSHAPED_FACTORY.id() + "\""), json);
        assertTrue(json.contains("\"line\":1"), json);
    }

    @Test
    void every_fix_compiles_and_clears_its_gap(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        List<Gap> before = example.model().gaps();
        assertEquals(List.of(GapKind.UNSHAPED_FACTORY, GapKind.UNSHAPED_FACTORY, GapKind.UNREADABLE_TYPE,
                GapKind.NOT_IN_PALETTE, GapKind.UNSHAPED_BUILDER, GapKind.UNSHAPED_BUILDER).stream().sorted().toList(),
                before.stream().map(Gap::kind).sorted().toList(), before::toString);

        GlueEdits edits = GlueEdits.open(example.model());
        List<String> lines = new ArrayList<>();
        before.forEach(gap -> lines.addAll(edits.fix(gap)));
        List<GlueEdits.Written> written = edits.write();

        assertEquals(6, lines.size(), lines::toString);
        assertTrue(written.stream().anyMatch(w -> w.before() == null
                && w.file().getFileName().toString().equals(GlueEdits.REFS + ".java")), written::toString);
        example.compile();
        assertEquals(List.of(), example.model().gaps());
        String refs = read(written.stream().filter(w -> w.before() == null).findFirst().orElseThrow().file());
        assertTrue(refs.contains("Ref.Of1<Farewell, Farewell> FAREWELL_TWICE = Farewell::twice"), refs);
        assertTrue(refs.contains("Ref.Of2<Farewell, String[][], Farewell> FAREWELL_SIGNED"), refs);
    }

    /** A second name of the old file still holds the old text: the new one took its place, and was not written over it. */
    @Test
    void a_changed_file_is_replaced_whole_and_put_back_whole(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        GlueEdits edits = GlueEdits.open(example.model());
        example.model().gaps().forEach(edits::fix);
        List<Path> seconds = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> all = Files.walk(work)) {
            files = all.filter(f -> f.toString().endsWith(".java")).toList();
        }
        for (Path file : files) {
            seconds.add(Files.createLink(file.resolveSibling(file.getFileName() + ".second"), file));
        }
        List<String> before = new ArrayList<>();
        for (Path file : files) before.add(read(file));

        List<GlueEdits.Written> written = edits.write();
        assertTrue(written.stream().anyMatch(w -> w.before() != null), written::toString);
        for (int i = 0; i < files.size(); i++) assertEquals(before.get(i), read(seconds.get(i)));
        GlueEdits.restore(written);
        for (int i = 0; i < files.size(); i++) assertEquals(before.get(i), read(files.get(i)));
    }

    @Test
    void a_point_adds_its_step_once(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        Point point = Point.parse(List.of("exclusive", "Greeting", "Greeting::times(I)", "loudly"),
                example.model().library());

        GlueEdits first = GlueEdits.open(example.model());
        assertTrue(first.point(point).isPresent());
        List<GlueEdits.Written> written = first.write();
        example.compile();
        String schema = read(written.getFirst().file()).replaceAll("\\s+", " ").replace("( (", "((");
        assertTrue(schema.contains("CallSchema<Greeting> GREETING_SCHEMA = CallSchema.of(Greeting.class)"), schema);
        assertTrue(schema.contains(".exclusive((Ref.Of2<Greeting, Integer, Greeting>) Greeting::times,"
                + " (Ref.Of1<Greeting, Greeting>) Greeting::loudly)"), schema);

        GlueEdits second = GlueEdits.open(example.model());
        assertEquals(Optional.empty(), second.point(point));
        assertEquals(List.of(), second.write());

        Point other = Point.parse(List.of("cleared-on", "Greeting", "loudly",
                "com.acme.demo.api.Greeting#times(I)Lcom/acme/demo/api/Greeting;"), example.model().library());
        assertEquals(other, Point.parse(List.of("clearedOn", "Greeting", "loudly",
                "com.acme.demo.api.Greeting#times(I)Lcom/acme/demo/api/Greeting;"), example.model().library()),
                "the step's own name, as a shown edit prints it, reads back");
        GlueEdits third = GlueEdits.open(example.model());
        assertTrue(third.point(other).isPresent());
        third.write();
        example.compile();
        assertTrue(read(written.getFirst().file()).contains(".clearedOn("), read(written.getFirst().file()));
    }

    @Test
    void a_point_names_one_member(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        IllegalArgumentException overloaded = assertThrows(IllegalArgumentException.class, () -> Point.parse(
                List.of("exclusive", "Greeting", "world", "loudly"), example.model().library()));
        assertTrue(overloaded.getMessage().contains("overloaded"), overloaded::getMessage);
        assertThrows(IllegalArgumentException.class, () -> Point.parse(
                List.of("converts", "Greeting", "to", "loudly", "world()"), example.model().library()));
        assertThrows(IllegalArgumentException.class, () -> Point.parse(
                List.of("reach", "Greeting", "to", "loudly"), example.model().library()));
        assertThrows(IllegalArgumentException.class, () -> Point.parse(
                List.of("exclusive", "Greeting", "to", "gone"), example.model().library()));
    }

    @Test
    void the_palette_edits_compile_show_and_hold_once(@TempDir Path work) throws IOException {
        Example example = Example.write(work);

        once(example, "show DemoApi::internalHelper", m -> m.glue().hidden().isEmpty());
        once(example, "hide DemoApi::internalHelper kept for the plugin's own tests",
                m -> m.glue().hidden().stream().anyMatch(h -> h.endsWith("DemoApi#internalHelper")));
        String label = once(example, "label DemoApi::greet Say hello", m -> true);
        assertTrue(label.contains(".label((Ref.Of1<String, String>) DemoApi::greet, \"Say hello\")"), label);
        String relabel = once(example, "label DemoApi::greet Hello", m -> true);
        assertTrue(relabel.contains("DemoApi::greet, \"Hello\")") && !relabel.contains("Say hello"),
                relabel);
        assertTrue(once(example, "entry-point DemoApi::greet on", m -> true).contains(".entryPoint("));
        assertTrue(!once(example, "entry-point DemoApi::greet off", m -> true).contains(".entryPoint("));
        once(example, "drop DemoApi", m -> m.glue().offered().isEmpty());
        String offered = once(example, "offer DemoApi util",
                m -> m.glue().offered().stream().anyMatch(o -> o.endsWith(".DemoApi")));
        assertTrue(offered.contains("Category.of(\"util\")"), offered);
    }

    @Test
    void the_type_edits_compile_show_and_hold_once(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        String world = "Greeting::world()";
        assertTrue(unshaped(example, "world", "()"), () -> example.model().gaps().toString());

        once(example, "add-shape " + world, m -> !unshaped(example, "world", "()"));
        once(example, "remove-shape " + world, m -> unshaped(example, "world", "()"));
        assertTrue(once(example, "lead Greeting::world(Ljava/lang/String;)", m -> true)
                .contains(".byDefault((Ref.Of1<String, Greeting>) Greeting::world)"));
        String lead = once(example, "lead " + world, m -> true);
        assertTrue(lead.contains(".byDefault((Ref.Of0<Greeting>) Greeting::world)") && !lead.contains("Of1<String, Greeting>"),
                lead);
        assertTrue(once(example, "fills " + world + " The world", m -> true)
                .contains(".fills((Ref.Of0<Greeting>) Greeting::world, \"The world\")"));

        GlueEdits refused = GlueEdits.open(example.model());
        IllegalStateException only = assertThrows(IllegalStateException.class, () -> refused.apply(
                GlueEdit.parse(List.of("remove-shape", "Greeting::to"), example.model().library())));
        assertTrue(only.getMessage().contains("only shape"), only::getMessage);
    }

    @Test
    void a_gap_fixed_and_a_fact_added_by_edit(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        assertTrue(unshaped(example, "world", "()"), () -> example.model().gaps().toString());
        Gap world = example.model().gaps().stream()
                .filter(g -> g.member().name().equals("world") && g.member().descriptor().startsWith("()"))
                .findFirst().orElseThrow();

        once(example, "fix " + world.kind().id() + " Greeting::world()", m -> !unshaped(example, "world", "()"));
        String schema = once(example, "add-fact exclusive Greeting Greeting::times(I) loudly", m -> true);
        assertTrue(schema.contains(".exclusive("), schema);

        IllegalArgumentException kind = assertThrows(IllegalArgumentException.class,
                () -> GlueEdit.parse(List.of("fix", "no-such", "Greeting"), example.model().library()));
        assertTrue(kind.getMessage().contains("no gap kind"), kind::getMessage);
    }

    @Test
    void a_fact_and_a_dismissal_come_off_as_they_went_on(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        GlueEdits pointed = GlueEdits.open(example.model());
        pointed.point(Point.parse(List.of("exclusive", "Greeting", "Greeting::times(I)", "loudly"),
                example.model().library()));
        pointed.write();

        String schema = once(example, "remove-fact exclusive Greeting Greeting::times(I) loudly", m -> true);
        assertTrue(schema.contains("CallSchema.of(Greeting.class)") && !schema.contains(".exclusive("), schema);

        Gap gap = example.model().gaps().getFirst();
        once(example, "dismiss " + gap.member() + " written by the host unaided",
                m -> !checked(example).gaps().contains(gap));
        once(example, "dismiss " + gap.member() + " written by hand", m -> !checked(example).gaps().contains(gap));
        assertEquals(1, Files.readAllLines(example.module().resolve(CheckFile.PATH)).size());
        once(example, "undismiss " + gap.member(), m -> checked(example).gaps().contains(gap));
    }

    @Test
    void an_edit_whose_rebuild_fails_puts_every_file_back(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        Path palette = files(example.module().resolve("src/main/java")).stream()
                .filter(p -> p.getFileName().toString().endsWith("Palette.java")).findFirst().orElseThrow();
        String before = read(palette);
        int[] reads = new int[1];
        PluginEngine engine = new PluginEngine(dir -> {
            if (reads[0]++ > 0) {
                throw new IOException("BUILD FAILURE: cannot find symbol");
            }
            return example.model();
        });

        PluginEngine.Answer answer = engine.editWords(example.module().getParent(),
                List.of("label", "DemoApi::greet", "Hi"));

        assertEquals(before, read(palette));
        assertTrue(answer.lines().getFirst().startsWith("Wrote label("), answer::text);
        assertEquals("Put every file back: BUILD FAILURE: cannot find symbol", answer.lines().getLast());
        assertEquals("Put every file back: BUILD FAILURE: cannot find symbol", answer.summary());
        assertTrue(!answer.clean());
    }

    @Test
    void an_edit_tells_its_stages_and_answers_in_one_line(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        PluginEngine engine = new PluginEngine(dir -> example.model());
        GlueEdit label = GlueEdit.parse(List.of("label", "DemoApi::greet", "Hi"), example.model().library());
        List<EditStage> stages = new ArrayList<>();

        PluginEngine.Answer answer = engine.edit(example.module().getParent(), List.of(label), stages::add);

        assertEquals(List.of(EditStage.READING, EditStage.WRITING, EditStage.BUILDING), stages);
        assertTrue(answer.summary().startsWith("Wrote label("), answer.summary());
        assertTrue(!answer.summary().contains("\n"), answer.summary());

        stages.clear();
        PluginEngine.Answer again = engine.edit(example.module().getParent(), List.of(label), stages::add);
        assertEquals(List.of(EditStage.READING, EditStage.WRITING), stages, "nothing written, nothing built");
        assertEquals("Nothing to change.", again.summary());
    }

    @Test
    void a_summary_names_the_first_and_counts_the_rest() {
        assertEquals("Wrote label(Api::greet)", PluginEngine.summary(List.of("label(Api::greet)"), List.of(), 3, 3));
        assertEquals("Wrote a and 2 more — 277 gaps to 276",
                PluginEngine.summary(List.of("a", "b", "c"), List.of(), 277, 276));
        assertEquals("Wrote a; Left b: why (and 1 more left) — 1 gap to 0",
                PluginEngine.summary(List.of("a"), List.of("Left b: why", "Left c: why"), 1, 0));
        assertEquals("Left b: it is labelled already",
                PluginEngine.summary(List.of(), List.of("Left b: it is\n  labelled already"), 0, 0));
    }

    @Test
    void an_edit_left_unwritten_is_no_clean_answer_and_one_session_writes_an_edit_once(@TempDir Path work)
            throws IOException {
        Example example = Example.write(work);
        PluginEngine engine = new PluginEngine(dir -> example.model());

        PluginEngine.Answer left = engine.editWords(example.module().getParent(),
                List.of("lead", "DemoApi::greet"));
        assertTrue(left.lines().getFirst().startsWith("Left lead DemoApi::greet: "), left::text);
        assertTrue(!left.clean(), left::text);

        GlueEdit label = GlueEdit.parse(List.of("label", "DemoApi::greet", "Hi"), example.model().library());
        PluginEngine.Answer twice = engine.edit(example.module().getParent(), List.of(label, label));
        assertTrue(twice.lines().get(1).endsWith(": so already."), twice::text);
        String palette = read(files(example.module().resolve("src/main/java")).stream()
                .filter(p -> p.getFileName().toString().endsWith("Palette.java")).findFirst().orElseThrow());
        assertEquals(1, palette.split("\\.label\\(", -1).length - 1, palette);

        PluginEngine.Answer hide = engine.editWords(example.module().getParent(),
                List.of("hide", "DemoApi::greet"));
        assertTrue(hide.lines().getFirst().startsWith("Left hide DemoApi::greet: ")
                && hide.lines().getFirst().contains("is labelled"), hide::text);
        assertTrue(!hide.clean());
    }

    @Test
    void an_edit_is_read_from_its_words(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        var library = example.model().library();

        GlueEdit hide = GlueEdit.parse(List.of("hide", "DemoApi::greet", "not", "for", "bots"), library);
        assertEquals(new GlueEdit.Hide(((GlueEdit.Hide) hide).member(), "not for bots"), hide);
        assertEquals("hide DemoApi::greet", hide.shown());
        assertTrue(GlueEdit.parse(List.of("dismiss", "Greeting", "a", "reason"), library)
                instanceof GlueEdit.Dismiss d && d.member().isType());
        assertThrows(IllegalArgumentException.class, () -> GlueEdit.parse(List.of("entry-point",
                "DemoApi::greet", "maybe"), library));
        assertThrows(IllegalArgumentException.class, () -> GlueEdit.parse(List.of("show", "DemoApi::greet",
                "extra"), library));
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> GlueEdit.parse(List.of("rename", "x"), library));
        assertTrue(unknown.getMessage().contains("hide <member> [why…]"), unknown::getMessage);
    }

    /**
     * Applies the edit {@code words} name, writes it, compiles the plugin and checks {@code shows} of its model; then
     * applies it again on the written glue, which writes nothing.
     *
     * @return the text of the files the edit wrote, joined
     */
    private static String once(Example example, String words, Predicate<PluginModel> shows)
            throws IOException {
        GlueEdit edit = GlueEdit.parse(List.of(words.split(" ")), example.model().library());
        GlueEdits first = GlueEdits.open(example.model());
        assertTrue(first.apply(edit).isPresent(), words);
        List<GlueEdits.Written> written = first.write();
        assertTrue(!written.isEmpty(), words);
        example.compile();
        PluginModel model = example.model();
        assertTrue(shows.test(model), () -> words + ": " + model.glue());

        GlueEdits second = GlueEdits.open(model);
        assertEquals(Optional.empty(), second.apply(GlueEdit.parse(List.of(words.split(" ")), model.library())),
                words);
        assertEquals(List.of(), second.write(), words);
        return written.stream().map(w -> read(w.file()).replaceAll("\\s+", " ").replace("( (", "(("))
                .collect(Collectors.joining("\n"));
    }

    private static boolean unshaped(Example example, String name, String parameters) {
        return example.model().gaps().stream().anyMatch(g -> g.kind() == GapKind.UNSHAPED_FACTORY
                && g.member().name().equals(name) && g.member().parameters().equals(parameters));
    }

    private static CheckFile.Result checked(Example example) {
        try {
            return CheckFile.read(example.module()).apply(example.model());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Grows the example's library by a gap of each kind a fix writes: two factories of the declared {@code Greeting}
     * (one an overload), its second chain step, and {@code Farewell}, built by a factory and called, which nothing
     * declares or offers, with a chain step.
     */
    private static void grow(Path librarySources) {
        try {
            Path greeting = files(librarySources).stream()
                    .filter(p -> p.getFileName().toString().equals("Greeting.java")).findFirst().orElseThrow();
            String text = read(greeting);
            int end = text.lastIndexOf('}');
            Files.writeString(greeting, text.substring(0, end)
                    + "    public static Greeting world() { return new Greeting(\"world\", 1); }\n"
                    + "    public static Greeting world(String who) { return new Greeting(who + \" world\", 1); }\n"
                    + "    public Greeting loudly() { return new Greeting(who.toUpperCase(), times); }\n}\n");
            String pkg = text.substring(text.indexOf("package ") + 8, text.indexOf(';'));
            Files.writeString(greeting.resolveSibling("Farewell.java"), "package " + pkg + ";\n\n"
                    + "public final class Farewell {\n"
                    + "    private final String who;\n"
                    + "    private Farewell(String who) { this.who = who; }\n"
                    + "    public static Farewell of(String who) { return new Farewell(who); }\n"
                    + "    public static String say(String who) { return \"Bye, \" + who; }\n"
                    + "    public String who() { return who; }\n"
                    + "    public Farewell twice() { return new Farewell(who + who); }\n"
                    + "    public Farewell signed(String[][] lines) { return this; }\n}\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * A generic factory, as the SDK's {@code <G> Do pressFirstSaying(Params.Of<G, List<String>>, Input)}: a bare
     * {@code writtenAs(Greeting::among)} leaves javac nothing to infer {@code G} from, so the shape is cast, its type
     * arguments kept and {@code G} standing for its bound.
     */
    @Test
    void a_generic_factory_is_shaped_by_a_cast_that_compiles(@TempDir Path work) throws IOException {
        Example example = Example.write(work, sources -> {
            try {
                Path greeting = files(sources).stream()
                        .filter(p -> p.getFileName().toString().equals("Greeting.java")).findFirst().orElseThrow();
                String text = read(greeting);
                Files.writeString(greeting, text.substring(0, text.lastIndexOf('}'))
                        + "    public static <G> Greeting among(java.util.Map<G, java.util.List<String>> names) {\n"
                        + "        return new Greeting(names.toString(), 1);\n    }\n"
                        + "    public java.util.Map<Object, java.util.List<String>> names() { return java.util.Map.of(); }\n}\n");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        List<Gap> gaps = example.model().gaps();
        Gap among = gaps.stream().filter(g -> g.member().name().equals("among")).findFirst().orElseThrow();

        GlueEdits edits = GlueEdits.open(example.model());
        edits.fix(among);
        List<GlueEdits.Written> written = edits.write();

        example.compile();
        String types = read(written.getFirst().file());
        assertTrue(types.contains("(Ref.Of1<Map<Object, List<String>>, Greeting>) Greeting::among"), types);
        assertTrue(example.model().gaps().stream().noneMatch(g -> g.member().name().equals("among")),
                example.model().gaps()::toString);
    }

    /**
     * A varargs factory ({@code Condition.xor(Condition...)}) is cast, a bare reference matching every arity of
     * {@code writtenAs}; one declaring a checked exception is no easy fix, no {@code Ref} naming it.
     */
    @Test
    void a_varargs_factory_is_cast_and_a_throwing_one_is_left_to_the_person(@TempDir Path work)
            throws IOException {
        Example example = Example.write(work, sources -> {
            try {
                Path greeting = files(sources).stream()
                        .filter(p -> p.getFileName().toString().equals("Greeting.java")).findFirst().orElseThrow();
                String text = read(greeting);
                Files.writeString(greeting, text.substring(0, text.lastIndexOf('}'))
                        + "    public static Greeting all(Greeting... parts) { return parts[0]; }\n"
                        + "    public static Greeting later(String who) throws InterruptedException {\n"
                        + "        return new Greeting(who, 1);\n    }\n}\n");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        PluginModel model = example.model();
        List<Gap> gaps = model.gaps();
        Gap all = gaps.stream().filter(g -> g.member().name().equals("all")).findFirst().orElseThrow();
        Gap later = gaps.stream().filter(g -> g.member().name().equals("later")).findFirst().orElseThrow();

        List<Gap> easy = GlueEdits.easy(model, gaps);
        assertTrue(!easy.contains(all), gaps::toString);
        assertTrue(!easy.contains(later), gaps::toString);
        IllegalStateException varargs = assertThrows(IllegalStateException.class,
                () -> GlueEdits.open(model).fix(all));
        assertTrue(varargs.getMessage().contains("varargs"), varargs.getMessage());
        IllegalStateException throwing = assertThrows(IllegalStateException.class,
                () -> GlueEdits.open(model).fix(later));
        assertTrue(throwing.getMessage().contains("InterruptedException"), throwing.getMessage());
    }

    /**
     * {@code writtenAs} reads a part back by its parameter's name: a factory whose parameter has no accessor
     * ({@code Area.between(found)} with no {@code found()}) is refused before it is written, never left to fail
     * the plugin's class load.
     */
    @Test
    void a_factory_whose_parts_have_no_reader_is_not_shaped(@TempDir Path work) throws IOException {
        Example example = Example.write(work, sources -> {
            try {
                Path greeting = files(sources).stream()
                        .filter(p -> p.getFileName().toString().equals("Greeting.java")).findFirst().orElseThrow();
                String text = read(greeting);
                Files.writeString(greeting, text.substring(0, text.lastIndexOf('}'))
                        + "    public static Greeting loud(String shout) { return new Greeting(shout, 3); }\n}\n");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        PluginModel model = example.model();
        List<Gap> gaps = model.gaps();
        Gap loud = gaps.stream().filter(g -> g.member().name().equals("loud")).findFirst().orElseThrow();

        assertTrue(!GlueEdits.easy(model, gaps).contains(loud), gaps::toString);
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> GlueEdits.open(model).fix(loud));
        assertTrue(refused.getMessage().contains("shout"), refused.getMessage());
    }

    /**
     * A factory holding a library type the plugin declares nowhere ({@code Button.of(Finder)}, 2026-12-21) is
     * refused before it is written, as {@code plugin validate}'s value-types check would refuse the shape; an enum
     * and a list of the declared type pass.
     */
    @Test
    void a_factory_holding_an_undeclared_part_is_not_shaped(@TempDir Path work) throws IOException {
        Example example = Example.write(work, sources -> {
            try {
                Path greeting = files(sources).stream()
                        .filter(p -> p.getFileName().toString().equals("Greeting.java")).findFirst().orElseThrow();
                String text = read(greeting);
                String pkg = text.substring(text.indexOf("package ") + 8, text.indexOf(';'));
                Files.writeString(greeting, text.substring(0, text.lastIndexOf('}'))
                        + "    public static Greeting by(Finder finder) { return new Greeting(\"by\", 1); }\n"
                        + "    public Finder finder() { return null; }\n"
                        + "    public static Greeting toned(Tone tone, java.util.List<Greeting> parts) {\n"
                        + "        return new Greeting(\"toned\", 1);\n    }\n"
                        + "    public Tone tone() { return null; }\n"
                        + "    public java.util.List<Greeting> parts() { return java.util.List.of(); }\n}\n");
                Files.writeString(greeting.resolveSibling("Finder.java"), "package " + pkg + ";\n\n"
                        + "public final class Finder {\n    private Finder() { }\n}\n");
                Files.writeString(greeting.resolveSibling("Tone.java"), "package " + pkg + ";\n\n"
                        + "public enum Tone { SOFT, LOUD }\n");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        PluginModel model = example.model();
        List<Gap> gaps = model.gaps();
        Gap by = gaps.stream().filter(g -> g.member().name().equals("by")).findFirst().orElseThrow();
        Gap toned = gaps.stream().filter(g -> g.member().name().equals("toned")).findFirst().orElseThrow();

        List<Gap> easy = GlueEdits.easy(model, gaps);
        assertTrue(!easy.contains(by), gaps::toString);
        assertTrue(easy.contains(toned), gaps::toString);
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> GlueEdits.open(model).fix(by));
        assertTrue(refused.getMessage().contains("Finder"), refused.getMessage());
    }

    /** Whether a member is in the palette is the author's choice: Fix the easy ones never offers it. */
    @Test
    void the_easy_fixes_leave_the_palette_choices_out(@TempDir Path work) throws IOException {
        Example example = Example.write(work, PluginModelTest::grow);
        PluginModel model = example.model();
        List<Gap> gaps = model.gaps();
        assertTrue(gaps.stream().anyMatch(g -> g.kind() == GapKind.NOT_IN_PALETTE), gaps::toString);

        List<Gap> easy = GlueEdits.easy(model, gaps);

        assertTrue(easy.stream().noneMatch(g -> g.kind() == GapKind.NOT_IN_PALETTE), easy::toString);
        assertEquals(gaps.size() - 1, easy.size(), easy::toString);
    }

    /** The example with {@code .writtenAs(Greeting::to)} removed, and the one gap that leaves. */
    static Gap removeShape(Example example) throws IOException {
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
        // None left since the SDK's Fix the easy ones (2026-12-20): the bound is the spike's, zero within it.
        assertTrue(builders <= 66, counts::toString);
        long undeclaredFactories = gaps.stream().filter(g -> g.kind() == GapKind.UNSHAPED_FACTORY
                && g.why().contains("neither")).count();
        assertTrue(undeclaredFactories <= 22, counts::toString);
    }

    /** The example written by {@code plugin new}'s template, its library compiled. */
    record Example(Path module, Path library) {

        static Example write(Path work) throws IOException {
            return write(work, sources -> {
            });
        }

        /** The example, {@code grow} given the library's sources before they are compiled. */
        static Example write(Path work, Consumer<Path> grow) throws IOException {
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
            grow.accept(project.resolve("demo/src/main/java"));
            Path library = Files.createDirectories(project.resolve("demo/target/classes"));
            List<String> arguments = new ArrayList<>(List.of("-parameters", "-cp",
                    System.getProperty("java.class.path") + File.pathSeparator + TOOLKIT, "-d", library.toString()));
            files(project.resolve("demo/src/main/java")).stream().map(Path::toString).forEach(arguments::add);
            assertEquals(0, javac.run(null, null, null, arguments.toArray(String[]::new)));
            return new Example(project.resolve("demo-plugin"), library);
        }

        /** Compiles the plugin module's sources against the library, as its build would. */
        void compile() throws IOException {
            Path out = Files.createDirectories(module.resolve("target/fix-classes"));
            List<String> arguments = new ArrayList<>(List.of("-parameters", "-proc:none", "-cp",
                    System.getProperty("java.class.path") + File.pathSeparator + TOOLKIT + File.pathSeparator
                            + library, "-d", out.toString()));
            files(module.resolve("src/main/java")).stream().map(Path::toString).forEach(arguments::add);
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                    arguments.toArray(String[]::new)));
        }

        PluginModel model() {
            List<Path> classpath = new ArrayList<>(base());
            classpath.add(TOOLKIT);
            return PluginModel.read(module, library, classpath);
        }

        /** The model with no library beside it, the library's classes still on the classpath to bind against. */
        PluginModel modelWithoutLibrary(String why) {
            List<Path> classpath = new ArrayList<>(base());
            classpath.add(TOOLKIT);
            classpath.add(library);
            return PluginModel.withoutLibrary(module, classpath, why, false);
        }
    }

    private static List<Path> base() {
        return Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator)).map(Path::of).toList();
    }

    static List<Path> files(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
