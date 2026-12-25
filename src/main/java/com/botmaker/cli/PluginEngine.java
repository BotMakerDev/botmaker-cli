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
import com.botmaker.cli.engine.PluginView;
import com.botmaker.cli.engine.Point;
import com.botmaker.cli.project.PluginModules;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The plugin engine's check and fix as one front end (2026-12-19, plan {@code 2026-12-19-plugin-engine.md} phase 9):
 * {@code botmaker plugin check} and {@code plugin fix} print its lines, and the core's {@code plugin_engine} tool
 * answers with them. It prints nothing itself; the model comes from {@link Models}, {@link Subjects#model} on this
 * computer.
 */
public final class PluginEngine {

    /** Where a plugin folder's model comes from: built and read, as {@link Subjects#model} does. */
    @FunctionalInterface
    public interface Models {
        PluginModel model(Path dir) throws IOException;
    }

    /**
     * What a check or a fix says, line by line, and whether no gap and no stale dismissal is left.
     *
     * @param summary an edit's answer in one line (plan {@code 2026-12-19-plugin-window-guidance.md} phase 2): what it
     *                wrote, left or put back, and how the gaps moved; empty for a check or a fix
     */
    public record Answer(List<String> lines, boolean clean, String summary) {
        public Answer {
            lines = List.copyOf(lines);
            summary = summary == null ? "" : summary;
        }

        public Answer(List<String> lines, boolean clean) {
            this(lines, clean, "");
        }

        public String text() {
            return String.join("\n", lines);
        }
    }

    private final Models models;

    public PluginEngine(Models models) {
        this.models = models;
    }

    /** The engine over Maven on this computer, its progress unsaid. */
    public static PluginEngine onThisComputer() {
        Console console = new Console(true);
        return new PluginEngine(new Subjects(console, new Mvn(console))::model);
    }

    /** The gaps {@code dir}'s plugin leaves, less those its {@link CheckFile} dismisses, and its stale dismissals. */
    public CheckFile.Result result(Path dir) throws IOException {
        return CheckFile.read(PluginModules.local(dir)).apply(models.model(dir));
    }

    /**
     * A check's facts and what it says of them.
     *
     * @param noLibrary why no library was compared, empty when one was
     */
    record Checked(CheckFile.Result result, String noLibrary, Answer answer) {
    }

    /** {@link #result} as {@code plugin check} prints it. */
    public Answer check(Path dir) throws IOException {
        return checked(dir).answer();
    }

    /** {@link #check} with the facts beside, for {@code plugin check --json}. */
    Checked checked(Path dir) throws IOException {
        PluginModel model = models.model(dir);
        CheckFile.Result result = CheckFile.read(PluginModules.local(dir)).apply(model);
        boolean compared = model.noLibrary().isEmpty();
        List<String> lines = new ArrayList<>();
        if (!compared) {
            lines.add("No library to compare: " + model.noLibrary() + ".");
        }
        // "No gap." would be said of a library nobody read.
        if (compared || !result.clean()) lines.addAll(text(result));
        // No library is clean only when the pom says so: a misspelled or dropped library dependency must not pass as a
        // plugin with no gap.
        return new Checked(result, model.noLibrary(),
                new Answer(lines, result.clean() && (compared || model.byDesign())));
    }

    /**
     * What the plugin window draws of {@code dir}'s plugin (plan {@code 2026-12-19-plugin-project.md} phase 4); a
     * plugin that cannot be read is a view of its build's first error, never a throw.
     */
    public PluginView view(Path dir) {
        try {
            PluginModel model = models.model(dir);
            return PluginView.of(model, CheckFile.read(PluginModules.local(dir)).apply(model));
        } catch (IOException | RuntimeException | LinkageError e) {
            return PluginView.failed(PluginView.firstError(e.getMessage() != null ? e.getMessage() : e.toString()));
        }
    }

    /**
     * Writes the fix of each gap named in {@code gaps} (as {@code check} prints its member), of every gap when none is
     * named and {@code point} is empty, and {@code point} ({@code <kind> <type> <call>…}) as its schema step; then reads
     * the plugin again and says what is left. A plugin that no longer builds gets every file put back.
     *
     * @throws IllegalArgumentException a gap that is not open, or a point the library cannot place
     */
    public Answer fix(Path dir, List<String> gaps, List<String> point) throws IOException {
        PluginModel model = models.model(dir);
        Path module = PluginModules.local(dir);
        List<Gap> open = CheckFile.read(module).apply(model).gaps();
        List<Gap> chosen = new ArrayList<>();
        for (String wanted : gaps) {
            // A type has up to two gaps of its own (unreadable, not in the palette): both are its.
            List<Gap> matching = open.stream().filter(g -> g.member().toString().equals(wanted)).toList();
            if (matching.isEmpty()) {
                throw new IllegalArgumentException("no gap of " + wanted + ": check lists them");
            }
            chosen.addAll(matching);
        }
        if (gaps.isEmpty() && point.isEmpty()) {
            chosen.addAll(open);
        }
        Point pointed = point.isEmpty() ? null : Point.parse(point, model.library());

        List<String> lines = new ArrayList<>();
        GlueEdits edits = GlueEdits.open(model);
        for (Gap gap : chosen) {
            try {
                edits.fix(gap).forEach(line -> lines.add("Wrote " + line));
            } catch (IllegalStateException e) {
                lines.add("Left " + gap.member() + ": " + e.getMessage());
            }
        }
        if (pointed != null) {
            lines.add(edits.point(pointed).map(line -> "Wrote " + line)
                    .orElse("The schema of " + pointed.owner() + " states it already."));
        }
        List<GlueEdits.Written> written = edits.write();
        if (written.isEmpty()) {
            lines.add("Nothing to change.");
            return new Answer(lines, open.isEmpty());
        }
        CheckFile.Result after;
        try {
            after = result(dir);
        } catch (IOException | RuntimeException e) {
            GlueEdits.restore(written);
            throw new IOException("put every file back: " + (e.getMessage() != null ? e.getMessage() : e), e);
        }
        lines.addAll(text(after));
        return new Answer(lines, after.clean());
    }

    /**
     * Writes each of {@code edits} (plan {@code 2026-12-19-plugin-project.md} phase 3), then reads the plugin again and
     * says what is left. An edit the glue says already writes nothing; one the engine cannot write is left with its
     * reason. A plugin that no longer builds gets every file put back, and the answer's last line says why.
     */
    public Answer edit(Path dir, List<GlueEdit> edits) throws IOException {
        return edit(dir, edits, stage -> {
        });
    }

    /** {@link #edit(Path, List)}, telling {@code stages} each stage as it begins: reading, writing, building. */
    public Answer edit(Path dir, List<GlueEdit> edits, Consumer<EditStage> stages) throws IOException {
        stages.accept(EditStage.READING);
        PluginModel model = models.model(dir);
        return edit(dir, model, m -> edits, stages);
    }

    /**
     * {@link #edit} of the one edit {@code words} names, as {@code plugin fix --edit} gives them.
     *
     * @throws IllegalArgumentException with the reason when the words name no edit, or nothing of the library
     */
    public Answer editWords(Path dir, List<String> words) throws IOException {
        return edit(dir, models.model(dir), model -> List.of(GlueEdit.parse(words, model.library())), stage -> {
        });
    }

    private Answer edit(Path dir, PluginModel model, Function<PluginModel, List<GlueEdit>> edits,
                        Consumer<EditStage> stages) throws IOException {
        List<GlueEdit> chosen = edits.apply(model);
        stages.accept(EditStage.WRITING);
        CheckFile.Result before = CheckFile.read(PluginModules.local(dir)).apply(model);
        List<String> lines = new ArrayList<>();
        List<String> wrote = new ArrayList<>();
        List<String> leftOnes = new ArrayList<>();
        GlueEdits session = GlueEdits.open(model);
        for (GlueEdit edit : chosen) {
            try {
                Optional<String> line = session.apply(edit);
                line.ifPresent(wrote::add);
                lines.add(line.map(l -> "Wrote " + l).orElse(edit.shown() + ": so already."));
            } catch (IllegalStateException e) {
                String left = "Left " + edit.shown() + ": " + (e.getMessage() != null ? e.getMessage() : e.toString());
                leftOnes.add(left);
                lines.add(left);
            }
        }
        List<GlueEdits.Written> written = session.write();
        if (written.isEmpty()) {
            lines.add("Nothing to change.");
            String summary = leftOnes.isEmpty() ? "Nothing to change." : summary(List.of(), leftOnes, 0, 0);
            return new Answer(lines, leftOnes.isEmpty() && before.clean(), summary);
        }
        stages.accept(EditStage.BUILDING);
        CheckFile.Result after;
        try {
            after = result(dir);
        } catch (IOException | RuntimeException e) {
            GlueEdits.restore(written);
            String why = e.getMessage() != null ? e.getMessage() : e.toString();
            lines.add("Put every file back: " + why);
            return new Answer(lines, false, "Put every file back: " + PluginView.firstError(why));
        }
        lines.addAll(text(after));
        return new Answer(lines, leftOnes.isEmpty() && after.clean(),
                summary(wrote, leftOnes, before.gaps().size(), after.gaps().size()));
    }

    /**
     * An edit's one line: the first file line it wrote and how many more, each edit it left, and the gaps' move when
     * they moved ({@code "Wrote … and 2 more — 277 gaps to 276"}).
     */
    static String summary(List<String> wrote, List<String> left, int gapsBefore, int gapsAfter) {
        List<String> parts = new ArrayList<>();
        if (!wrote.isEmpty()) {
            parts.add("Wrote " + wrote.getFirst() + (wrote.size() > 1 ? " and " + (wrote.size() - 1) + " more" : ""));
        }
        if (!left.isEmpty()) {
            // A reason of several lines stays one line here; the report keeps it whole.
            parts.add(left.getFirst().replaceAll("\\s*\\R\\s*", " ") + (left.size() > 1 ? " (and " + (left.size() - 1) + " more left)" : ""));
        }
        String said = String.join("; ", parts);
        return gapsBefore == gapsAfter ? said
                : said + " — " + gapsBefore + " gap" + (gapsBefore == 1 ? "" : "s") + " to " + gapsAfter;
    }

    /** The report's lines: each kind's gaps under its name, then the stale dismissals, then the count. */
    public static List<String> text(CheckFile.Result result) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<GapKind, List<Gap>> kind : byKind(result.gaps()).entrySet()) {
            lines.add(kind.getKey().displayName() + " (" + kind.getValue().size() + ")");
            kind.getValue().forEach(g -> lines.add("  " + g.member() + " — " + g.why()));
            lines.add("");
        }
        if (!result.findings().isEmpty()) {
            lines.add(CheckFile.PATH + " (" + result.findings().size() + ")");
            result.findings().forEach(f -> lines.add("  line " + f.line().number() + ": " + f.line().member() + " — "
                    + f.why()));
            lines.add("");
        }
        if (result.clean()) {
            lines.add("No gap.");
        } else {
            lines.add(result.gaps().size() + " gap(s), " + result.findings().size() + " stale dismissal(s). Dismiss"
                    + " a gap in " + CheckFile.PATH + ": `<member> <reason>`.");
        }
        return lines;
    }

    private static Map<GapKind, List<Gap>> byKind(List<Gap> gaps) {
        Map<GapKind, List<Gap>> kinds = new EnumMap<>(GapKind.class);
        gaps.forEach(g -> kinds.computeIfAbsent(g.kind(), k -> new ArrayList<>()).add(g));
        return kinds;
    }
}
