// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.PluginModelTest.Example;
import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.GlueKind;
import com.botmaker.cli.engine.GlueStep;
import com.botmaker.cli.engine.LibraryApi;
import com.botmaker.cli.engine.PluginModel;
import com.botmaker.cli.engine.Point;
import com.botmaker.cli.engine.PluginView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        Point fact = Point.of("after", greeting.name(), List.of(greeting.members().getFirst(),
                greeting.members().getLast()));
        assertEquals("after", fact.step());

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

    private static PluginView.TypeView type(PluginView view, String suffix) {
        return view.types().stream().filter(t -> t.name().endsWith(suffix)).findFirst()
                .orElseThrow(() -> new AssertionError(suffix + " in " + view.types()));
    }
}
