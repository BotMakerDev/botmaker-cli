// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.PluginModelTest.Example;
import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GapStatus;
import com.botmaker.cli.engine.GlueEdit;
import com.botmaker.cli.engine.GlueKind;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.LibraryApi;
import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.Member;
import com.botmaker.cli.engine.PluginModel;
import com.botmaker.cli.engine.Point;
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.StepName;
import com.botmaker.plugin.api.catalog.Category;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the plugin window draws, on the example {@code plugin new} writes (plan {@code 2026-12-19-plugin-project.md} phase 4). */
class PluginViewTest {

    @Test
    void the_example_shows_its_type_palette_and_values_with_no_gap(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        PluginModel model = example.model();

        PluginView view = PluginView.of(model, CheckFile.read(example.module()).apply(model));

        assertEquals("", view.failure());
        assertEquals("", view.noLibrary());
        assertTrue(view.counts().values().stream().allMatch(c -> c == 0), view.counts()::toString);
        assertEquals(GapKind.values().length - 1, view.counts().size(), "every kind counted");
        assertTrue(view.types().stream().allMatch(t -> t.gaps().isEmpty()));
        assertEquals(List.of(), view.easy());

        PluginView.TypeView greeting = type(view, ".Greeting");
        assertEquals(List.of("value", "writtenAs"), greeting.shapes().stream().map(GlueStep::step).toList());
        GlueStep shape = greeting.shapes().get(1);
        assertEquals("to", shape.members().getFirst().name());
        assertTrue(shape.file().startsWith("src/main/java/") && shape.line() > 0, shape::toString);
        assertTrue(greeting.members().stream().anyMatch(m -> m.id().name().equals("to")
                && m.role() == LibraryApi.Role.FACTORY), greeting.members()::toString);
        Point fact = Point.of(StepName.AFTER, greeting.name(), List.of(greeting.members().getFirst(),
                greeting.members().getLast()));
        assertEquals(StepName.AFTER, fact.step());

        PluginView.TypeView api = type(view, ".DemoApi");
        GlueStep offer = api.palette().stream().filter(s -> s.step().equals("offer")).findFirst().orElseThrow();
        assertEquals("util", offer.words().getFirst(), "the category by its id");
        GlueStep hidden = api.palette().stream().filter(s -> s.step().equals("hidden")).findFirst().orElseThrow();
        assertEquals("internalHelper", hidden.members().getFirst().name());

        assertTrue(view.readOnly().stream().anyMatch(s -> s.kind() == GlueKind.VALUES && s.step().equals("WELCOME")),
                view.readOnly()::toString);
        assertTrue(view.readOnly().stream().anyMatch(s -> s.kind() == GlueKind.WINDOWS && s.step().equals("GREETEE")),
                view.readOnly()::toString);
        assertTrue(view.readOnly().stream().allMatch(s -> s.line() > 0 && s.file().endsWith(".java")));
        assertEquals(List.of(GlueKind.TYPES, GlueKind.PALETTE, GlueKind.REFS, GlueKind.CALL_FACTS, GlueKind.VALUES,
                GlueKind.WINDOWS), view.byKind().stream().map(PluginView.KindView::kind).toList());
    }

    @Test
    void a_removed_shape_puts_its_type_first_and_counts_one(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        PluginModelTest.removeShape(example);
        PluginModel model = example.model();

        PluginView view = PluginView.of(model, CheckFile.read(example.module()).apply(model));

        PluginView.TypeView first = view.types().getFirst();
        assertTrue(first.name().endsWith(".Greeting"), first::toString);
        assertEquals(1, first.gaps().size());
        assertEquals(1, view.counts().get(GapKind.UNSHAPED_FACTORY));
        assertEquals(1, view.byKind().getFirst().gaps().size(), "a shape's gap is the types tab's");
        assertEquals(first.gaps(), view.easy(), "a missing shape the engine writes alone");
        assertEquals(first.gaps(), CheckFile.read(example.module()).apply(example.model()).gaps(),
                "the dry run saved nothing");
    }

    @Test
    void a_plugin_with_no_library_shows_its_glue_and_no_gap(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        PluginModel model = example.modelWithoutLibrary("no library here");

        PluginView view = PluginView.of(model, CheckFile.read(example.module()).apply(model));

        assertEquals("no library here", view.noLibrary());
        assertTrue(view.types().stream().allMatch(t -> t.gaps().isEmpty()));
        assertTrue(type(view, ".DemoApi").palette().stream().anyMatch(s -> s.step().equals("offer")),
                "the palette still shown");
        String said = new PluginEngine(dir -> model).check(example.module()).lines().getFirst();
        assertEquals("No library to compare: no library here.", said);
    }

    @Test
    void a_plugin_that_does_not_build_is_its_first_error(@TempDir Path work) {
        PluginEngine engine = new PluginEngine(dir -> {
            throw new IOException("the plugin does not compile:\n[INFO] Scanning\n[ERROR] COMPILATION ERROR :\n"
                    + "[ERROR] /x/src/main/java/a/B.java:[3,5] ';' expected\n[ERROR] -> [Help 1]");
        });

        PluginView view = engine.view(work);

        assertEquals("[ERROR] /x/src/main/java/a/B.java:[3,5] ';' expected", view.failure());
        assertTrue(view.types().isEmpty() && view.byKind().isEmpty(), "nothing to edit");
    }

    @Test
    void each_gap_kind_has_its_status() {
        assertEquals(GapStatus.PROBLEM, GapKind.UNREADABLE_TYPE.status());
        assertEquals(GapStatus.PROBLEM, GapKind.UNSHAPED_FACTORY.status());
        assertEquals(GapStatus.PROBLEM, GapKind.UNSHAPED_BUILDER.status());
        assertEquals(GapStatus.SUGGESTION, GapKind.NO_REF.status());
        assertEquals(GapStatus.CHOICE, GapKind.NOT_IN_PALETTE.status());
        assertTrue(Arrays.stream(GapKind.values()).filter(k -> k != GapKind.UNKNOWN)
                .noneMatch(k -> k.whyItMatters().isBlank()), "every kind says why it matters");
    }

    @Test
    void a_type_with_only_a_choice_is_no_fault_and_no_next_step() {
        Member say = new Member("a.Farewell", "say", "(Ljava/lang/String;)Ljava/lang/String;");
        Member of = new Member("a.Farewell", "of", "(Ljava/lang/String;)La/Farewell;");
        PluginView.TypeView farewell = new PluginView.TypeView("a.Farewell",
                List.of(new Gap(GapKind.NOT_IN_PALETTE, Member.type("a.Farewell"), "not offered")), List.of(),
                List.of(), List.of(), List.of(), List.of(new LibraryMember(say, LibraryApi.Role.STATIC),
                        new LibraryMember(of, LibraryApi.Role.FACTORY)));
        PluginView view = view(List.of(farewell));

        assertEquals(GapStatus.CHOICE, farewell.status());
        assertEquals(PluginView.PaletteState.UNDECIDED, farewell.paletteState(say));
        assertEquals(PluginView.PaletteState.HIDDEN, farewell.paletteState(of), "the gap is about statics only");
        assertTrue(GapStatus.WORST_FIRST.compare(GapStatus.UNKNOWN, GapStatus.FINE) < 0, "an unknown gap is a gap");
        assertEquals(List.of(), view.next());
    }

    @Test
    void next_puts_problems_first_then_the_type_a_bot_reaches_most() {
        PluginView.TypeView small = typeWith("a.Small", GapKind.UNSHAPED_FACTORY, 1);
        PluginView.TypeView big = typeWith("a.Big", GapKind.UNSHAPED_FACTORY, 3);
        PluginView.TypeView overload = typeWith("a.Over", GapKind.NO_REF, 9);
        PluginView view = view(List.of(overload, small, big));

        assertEquals(List.of("a.Big", "a.Small", "a.Over"),
                view.next().stream().map(g -> g.member().owner()).toList());
        assertEquals(GapStatus.SUGGESTION, overload.status());
        assertEquals(GapStatus.FINE, typeWith("a.Fine", null, 1).status());
    }

    @Test
    void internal_is_a_package_segment_not_a_prefix() {
        assertTrue(typeWith("a.internal.B", null, 0).internal());
        assertFalse(typeWith("a.internals.B", null, 0).internal());
        assertEquals("", typeWith("B", null, 0).packageName());
        assertEquals("a.internal", typeWith("a.internal.B", null, 0).packageName());
    }

    @Test
    void the_example_shows_its_shelves_and_palette_states(@TempDir Path work) throws IOException {
        Example example = Example.write(work);
        PluginModel model = example.model();

        PluginView view = PluginView.of(model, CheckFile.read(example.module()).apply(model));

        PluginView.TypeView api = type(view, ".DemoApi");
        assertEquals("util", api.category());
        Member helper = api.members().stream().map(LibraryMember::id)
                .filter(m -> m.name().equals("internalHelper")).findFirst().orElseThrow();
        assertEquals(PluginView.PaletteState.HIDDEN, api.paletteState(helper));
        assertTrue(api.members().stream().anyMatch(m -> api.paletteState(m.id()) == PluginView.PaletteState.OFFERED),
                api.members()::toString);
        List<PluginView.Shelf> shelves = view.inventory();
        assertTrue(shelves.stream().anyMatch(s -> s.label().equals(Category.of("util").label()) && s.count() > 0
                && s.category().equals("util")), shelves::toString);
        assertTrue(shelves.stream().anyMatch(s -> s.label().equals(GlueKind.VALUES.displayName())), shelves::toString);
        assertTrue(shelves.stream().anyMatch(s -> s.label().equals(GlueKind.WINDOWS.displayName())), shelves::toString);
        assertEquals(List.of(), view.next(), "the example owes nothing");
    }

    @Test
    void an_edit_names_the_type_it_is_about() {
        Member open = new Member("a.Greeting", "open", "()La/Greeting;");

        assertEquals("a.Greeting", new GlueEdit.Hide(open, "").type());
        assertEquals("a.Other", new GlueEdit.Offer("a.Other", "util").type());
        assertEquals("a.Greeting", new GlueEdit.Fix(new Gap(GapKind.NO_REF, open, "why")).type());
        assertEquals("a.Greeting", new GlueEdit.Dismiss(Member.type("a.Greeting"), "kept").type());
    }

    @Test
    void a_failed_view_has_no_queue_and_no_shelf() {
        PluginView failed = PluginView.failed("[ERROR] a.java:[1,1] nope");

        assertEquals(List.of(), failed.next());
        assertEquals(List.of(), failed.inventory());
    }

    private static PluginView view(List<PluginView.TypeView> types) {
        return new PluginView(types, List.of(), Map.of(), List.of(), List.of(), "", "", List.of());
    }

    /** A type of {@code factories} factories and, unless {@code gap} is null, one gap of that kind on its first. */
    private static PluginView.TypeView typeWith(String name, GapKind gap, int factories) {
        List<LibraryMember> members = IntStream.range(0, factories)
                .mapToObj(i -> new LibraryMember(new Member(name, "f" + i, "()L" + name.replace('.', '/') + ";"),
                        LibraryApi.Role.FACTORY))
                .toList();
        List<Gap> gaps = gap == null ? List.of()
                : List.of(new Gap(gap, members.isEmpty() ? Member.type(name) : members.getFirst().id(), "why"));
        return new PluginView.TypeView(name, gaps, List.of(), List.of(), List.of(), List.of(), members);
    }

    private static PluginView.TypeView type(PluginView view, String suffix) {
        return view.types().stream().filter(t -> t.name().endsWith(suffix)).findFirst()
                .orElseThrow(() -> new AssertionError(suffix + " in " + view.types()));
    }
}
