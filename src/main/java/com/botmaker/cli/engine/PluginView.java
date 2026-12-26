// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.LibraryType;
import com.botmaker.plugin.api.catalog.Category;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What the plugin window draws (plan {@code 2026-12-19-plugin-project.md} phase 4): the engine's model and its open
 * gaps as plain records, by type and by kind of glue. The core sends it as is; the window keeps nothing else.
 *
 * @param types     each type the library has or the glue names, by {@linkplain TypeView#status status} (problems first,
 *                  fine last), then by name
 * @param byKind    the same gaps and steps by kind of glue, one entry per kind, in the kinds' order
 * @param counts    the open gaps by kind, every kind present
 * @param stale     the dismissals of {@code check.txt} that dismiss nothing
 * @param readOnly  the steps the window does not edit (values, windows, toolbar, editors), each with its line
 * @param failure   why the plugin could not be read, the build's first error; empty when it was
 * @param noLibrary why there is no library to compare, empty when there is one
 * @param easy      the open gaps whose fix the engine writes alone, in order: the Overview's <i>Fix the easy ones</i>
 */
public record PluginView(List<TypeView> types, List<KindView> byKind, Map<GapKind, Integer> counts,
                         List<CheckFile.Finding> stale, List<GlueStep> readOnly, String failure, String noLibrary,
                         List<Gap> easy) {

    public PluginView {
        types = types == null ? List.of() : List.copyOf(types);
        byKind = byKind == null ? List.of() : List.copyOf(byKind);
        counts = counts == null ? Map.of() : Map.copyOf(counts);
        stale = stale == null ? List.of() : List.copyOf(stale);
        readOnly = readOnly == null ? List.of() : List.copyOf(readOnly);
        failure = failure == null ? "" : failure;
        noLibrary = noLibrary == null ? "" : noLibrary;
        easy = easy == null ? List.of() : List.copyOf(easy);
    }

    /**
     * One type's page: its gaps and the glue about it, by tab.
     *
     * @param name    its binary name
     * @param gaps    its own gaps and its members'
     * @param shapes  its declaration and shapes ({@link GlueKind#TYPES})
     * @param refs    the {@code Ref} constants of its members
     * @param facts   its call facts
     * @param palette the palette steps about it or its members
     * @param members its public members in the library, with their roles; empty for a type only the glue names
     */
    public record TypeView(String name, List<Gap> gaps, List<GlueStep> shapes, List<GlueStep> refs,
                           List<GlueStep> facts, List<GlueStep> palette, List<LibraryMember> members) {
        public TypeView {
            Objects.requireNonNull(name, "name");
            members = members == null ? List.of() : List.copyOf(members);
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
            shapes = shapes == null ? List.of() : List.copyOf(shapes);
            refs = refs == null ? List.of() : List.copyOf(refs);
            facts = facts == null ? List.of() : List.copyOf(facts);
            palette = palette == null ? List.of() : List.copyOf(palette);
        }

        /** Its package, empty for a type of the default package. */
        public String packageName() {
            int dot = name.lastIndexOf('.');
            return dot < 0 ? "" : name.substring(0, dot);
        }

        /** Whether a segment of its package is {@code internal}: what a bot only receives, hidden by default. */
        public boolean internal() {
            return Arrays.asList(packageName().split("\\.")).contains("internal");
        }

        /** Its worst gap's status, {@link GapStatus#FINE} with none. */
        public GapStatus status() {
            return gaps.stream().map(g -> g.kind().status()).min(GapStatus.WORST_FIRST).orElse(GapStatus.FINE);
        }

        /** How many of its members a bot reaches without an instance or along a chain: factories, steps, statics. */
        public int reached() {
            return (int) members.stream().filter(m -> REACHED.contains(m.role())).count();
        }

        /** The category its palette offer names by id, empty when it is not offered. */
        public String category() {
            return offer().map(s -> s.words().isEmpty() || s.words().getFirst().isBlank() ? ""
                    : s.words().getFirst()).orElse("");
        }

        /**
         * Where {@code member} stands in the palette: hidden by name (all its overloads, as the host hides them),
         * offered with its type, undecided while it is a static of a type with a not-in-palette gap (what that gap is
         * about), else hidden (a type reached, or a gap dismissed).
         */
        public PaletteState paletteState(Member member) {
            boolean hidden = palette.stream().anyMatch(s -> s.named() == StepName.HIDDEN && s.members().stream()
                    .anyMatch(m -> m.name().equals(member.name())));
            if (hidden) return PaletteState.HIDDEN;
            if (offer().isPresent()) return PaletteState.OFFERED;
            boolean isStatic = members.stream().anyMatch(m -> m.id().equals(member)
                    && m.role() == LibraryApi.Role.STATIC);
            return isStatic && gaps.stream().anyMatch(g -> g.kind() == GapKind.NOT_IN_PALETTE)
                    ? PaletteState.UNDECIDED : PaletteState.HIDDEN;
        }

        private Optional<GlueStep> offer() {
            return palette.stream().filter(s -> s.named() == StepName.OFFER).findFirst();
        }
    }

    /** A member's place in the palette, the window's palette filter. */
    public enum PaletteState {
        OFFERED("offered", "Offered"),
        HIDDEN("hidden", "Hidden"),
        UNDECIDED("undecided", "Not decided"),
        UNKNOWN("unknown", "Unknown");

        private final String id;
        private final String displayName;

        PaletteState(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        public static PaletteState fromId(String id) {
            return Arrays.stream(values()).filter(s -> s.id.equals(id)).findFirst().orElse(UNKNOWN);
        }
    }

    /**
     * One tile of what a bot's author gets: a palette category, or values, or windows, with how many it holds.
     *
     * @param category the category's id, which {@link TypeView#category()} names; empty for values and windows
     */
    public record Shelf(String label, int count, String category) {
        public Shelf {
            Objects.requireNonNull(label, "label");
            category = category == null ? "" : category;
        }
    }

    private static final Set<LibraryApi.Role> REACHED = Set.of(LibraryApi.Role.FACTORY, LibraryApi.Role.BUILDER,
            LibraryApi.Role.STATIC);

    /**
     * The Overview's queue (spec decision 2 and § The how): the open problems, then the suggestions, each by the owning
     * type's {@linkplain TypeView#reached reached} members, most first, then by member. Choices never enter it.
     */
    public List<Gap> next() {
        Map<String, Integer> reached = new HashMap<>();
        types.forEach(t -> reached.put(t.name(), t.reached()));
        return types.stream().flatMap(t -> t.gaps().stream()).filter(g -> g.kind().status().queued())
                .sorted(Comparator.comparing((Gap g) -> g.kind().status(), GapStatus.WORST_FIRST)
                        .thenComparing(g -> -reached.getOrDefault(g.member().owner(), 0))
                        .thenComparing(g -> g.member().toString()))
                .toList();
    }

    /**
     * What a bot's author gets, the Overview's tiles: each palette category, by id, with the blocks its offers bring
     * (the offered factories, chain steps and statics, less the hidden ones), in the order first offered, then the
     * read-only values and windows by kind. Empty shelves are left out.
     */
    public List<Shelf> inventory() {
        Map<String, Integer> categories = new LinkedHashMap<>();
        for (TypeView type : types) {
            if (type.category().isEmpty()) continue;
            int offered = (int) type.members().stream()
                    .filter(m -> REACHED.contains(m.role()) && type.paletteState(m.id()) == PaletteState.OFFERED)
                    .count();
            categories.merge(type.category(), offered, Integer::sum);
        }
        List<Shelf> shelves = new ArrayList<>();
        categories.forEach((id, count) -> shelves.add(new Shelf(Category.of(id).label(), count, id)));
        for (GlueKind kind : List.of(GlueKind.VALUES, GlueKind.WINDOWS)) {
            shelves.add(new Shelf(kind.displayName(), (int) readOnly.stream().filter(s -> s.kind() == kind).count(),
                    ""));
        }
        return shelves.stream().filter(s -> s.count() > 0).toList();
    }

    /** One kind's tab: its open gaps first, then the glue of that kind. */
    public record KindView(GlueKind kind, List<Gap> gaps, List<GlueStep> steps) {
        public KindView {
            Objects.requireNonNull(kind, "kind");
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
            steps = steps == null ? List.of() : List.copyOf(steps);
        }
    }

    /** The view of {@code model}, {@code result} its gaps less the dismissed ones. */
    public static PluginView of(PluginModel model, CheckFile.Result result) {
        List<GlueStep> steps = model.glue().steps().stream()
                .sorted(Comparator.comparing(GlueStep::file).thenComparingInt(GlueStep::line)).toList();
        Set<String> names = new LinkedHashSet<>();
        model.library().types().forEach(t -> names.add(t.name()));
        steps.stream().filter(s -> s.kind().editable() && !s.type().isEmpty()).forEach(s -> names.add(s.type()));

        List<TypeView> types = new ArrayList<>();
        for (String name : names) {
            types.add(new TypeView(name, result.gaps().stream().filter(g -> g.member().owner().equals(name)).toList(),
                    of(steps, GlueKind.TYPES, name), of(steps, GlueKind.REFS, name),
                    of(steps, GlueKind.CALL_FACTS, name), of(steps, GlueKind.PALETTE, name),
                    model.type(name).map(LibraryType::members).orElse(List.of())));
        }
        types.sort(Comparator.comparing(TypeView::status, GapStatus.WORST_FIRST).thenComparing(TypeView::name));

        List<KindView> kinds = Arrays.stream(GlueKind.values()).filter(k -> k != GlueKind.UNKNOWN)
                .map(k -> new KindView(k, result.gaps().stream().filter(g -> GlueKind.of(g.kind()) == k).toList(),
                        steps.stream().filter(s -> s.kind() == k).toList()))
                .toList();

        Map<GapKind, Integer> counts = new EnumMap<>(GapKind.class);
        Arrays.stream(GapKind.values()).filter(k -> k != GapKind.UNKNOWN).forEach(k -> counts.put(k, 0));
        result.gaps().forEach(g -> counts.merge(g.kind(), 1, Integer::sum));

        return new PluginView(types, kinds, counts, result.findings(),
                steps.stream().filter(s -> !s.kind().editable()).toList(), "", model.noLibrary(),
                GlueEdits.easy(model, result.gaps()));
    }

    /** The view of a plugin that could not be read: {@code why}, its build's first error, and nothing to edit. */
    public static PluginView failed(String why) {
        return new PluginView(List.of(), List.of(), Map.of(), List.of(), List.of(),
                why == null || why.isBlank() ? "the plugin could not be read" : why, "", List.of());
    }

    /**
     * The first line of {@code message} that says what failed: a compiler's {@code [ERROR] …java:[l,c]} line when there
     * is one, else the first {@code [ERROR]} line, else the first line.
     */
    public static String firstError(String message) {
        if (message == null || message.isBlank()) {
            return "";
        }
        List<String> lines = message.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        return lines.stream().filter(l -> l.startsWith("[ERROR]") && l.contains(".java")).findFirst()
                .or(() -> lines.stream().filter(l -> l.startsWith("[ERROR]")).findFirst())
                .orElse(lines.getFirst());
    }

    private static List<GlueStep> of(List<GlueStep> steps, GlueKind kind, String type) {
        return steps.stream().filter(s -> s.kind() == kind && s.type().equals(type)).toList();
    }
}
