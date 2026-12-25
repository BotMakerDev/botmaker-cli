// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.cli.validate.PluginApi.Element;
import com.botmaker.cli.validate.RemovalCheck.Release;
import com.botmaker.java.index.nav.OwnBody;
import com.botmaker.plugin.api.meta.Migrate;
import com.botmaker.plugin.host.PluginPoms;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What a plugin owes the bots built on it (2026-12-16, {@code botmaker plugin migrate}): each element it deprecates for
 * removal, and each one gone since its last release, with how it stands. The same questions {@link Check#MIGRATIONS}
 * and {@link Check#REMOVALS} ask, listed whole rather than judged, so a command or a window can offer to settle each
 * open one. Prints nothing.
 *
 * @param last         the release compared with, as resolved
 * @param pluginClass  the plugin's declared class, which a new {@code Migrations} class goes beside; {@code null} when
 *                     the build is not one plugin
 * @param items        each element, deprecated ones first, then the gone ones
 * @param notes        what could not be read, said once each
 */
public record Owed(LastRelease last, String pluginClass, List<Item> items, List<String> notes) {

    /** How an element stands. */
    public enum State {
        /** Its own body says what replaces it. */
        OWN_BODY("its own body is its rule"),
        /** A {@code @Migrate} rule names it. */
        RULE("a @Migrate rule"),
        /** {@code @Migrate.Dropped}: nothing replaces it. */
        DROPPED("dropped"),
        /** A type it is in is deprecated and covered, or it is a static member of one whose each member is. */
        WITH_TYPE("covered with its type"),
        /** Gone, and the pom's {@code <botmaker.removed>} lists it. */
        LISTED("listed as removed"),
        /** Deprecated, and the sources that would say how it is covered could not be read. */
        UNREAD("deprecated; no sources to read how it is covered"),
        /** Nothing says what replaces it. */
        OPEN("open");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * One element.
     *
     * @param kind       what it is
     * @param owner      its type's binary name ({@code a.Outer$Inner}), a type's own
     * @param name       a method's or field's name; empty for a type and a constructor
     * @param params     its parameters' simple types, as a rule's signature writes them
     * @param display    how a report names it
     * @param gone       whether a bot's use of it breaks since the last release, rather than it being deprecated in this
     *                   build
     * @param change     for one gone that is still there in another form, how it changed ({@code was made static}); else
     *                   empty
     * @param state      how it stands
     * @param why        for an open one, why; else empty
     * @param file       the source declaring it, below the source root ({@code a/Api.java}); {@code null} when gone
     * @param rule       the {@code @Migrate} rule naming it, body empty, as a tree; {@code null} when gone
     * @param restorable whether it is a member gone while its type stays, which can be put back from the last release
     */
    public record Item(Migrate.Kind kind, String owner, String name, List<String> params, String display, boolean gone,
                       String change, State state, String why, String file, OwnBody.Rule rule, boolean restorable) {

        public Item {
            params = List.copyOf(params);
        }

        /** One with no declaration read, so no rule to write. */
        private static Item unread(Element element, boolean gone, String change, State state, String why,
                                   boolean restorable) {
            return new Item(element.kind(), element.owner(), element.name(), element.params(), element.display(), gone,
                    change, state, why, null, null, restorable);
        }

        public boolean changed() {
            return !change.isEmpty();
        }

        public boolean open() {
            return state == State.OPEN;
        }
    }

    public Owed {
        items = List.copyOf(items);
        notes = List.copyOf(notes);
    }

    /** Whether any element is {@link State#OPEN}. */
    public boolean anyOpen() {
        return items.stream().anyMatch(Item::open);
    }

    /** The last release's sources by entry name, which a member gone is put back from; empty when it has none. */
    public Map<String, String> lastSources() throws IOException {
        return last.sources() == null ? Map.of() : RemovalCheck.sources(last.sources());
    }

    /** What {@code subject}, a build whose first classpath entry is the plugin, owes. */
    public static Owed of(PluginSubject subject) throws IOException {
        Path own = subject.classpath().getFirst();
        List<Path> rest = subject.classpath().subList(1, subject.classpath().size());
        Release build = Release.read(own);
        PluginApi now = build.api();
        List<PluginPoms.PluginPom> poms = PluginPoms.read(own);
        String pluginClass = poms.size() == 1 ? poms.getFirst().pluginClass() : null;
        List<Item> items = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        List<Element> deprecated = build.shown().stream().filter(Element::forRemoval).toList();
        if (!deprecated.isEmpty()) {
            Map<String, String> sources = MigrationCheck.sources(subject.pom(), own);
            if (sources == null) {
                notes.add("no sources beside the pom or the jar: how each deprecated element stands is unknown");
                for (Element element : deprecated) {
                    items.add(Item.unread(element, false, "", State.UNREAD, "", false));
                }
            } else {
                MigrationCheck.Coverage coverage = MigrationCheck.coverage(now, sources, own, rest);
                for (Element element : deprecated) items.add(item(element, false, "", coverage, null, false));
            }
        }

        LastRelease last = subject.last();
        if (last.missing() != null) {
            notes.add("the last release could not be compared with: " + last.missing());
        } else if (!last.first()) {
            Release released = Release.read(last.classes());
            PluginApi before = released.api();
            Set<String> listed = new LinkedHashSet<>(RemovalCheck.removed(subject.pom()));
            MigrationCheck.Coverage coverage = null;
            if (last.sources() == null) {
                notes.add(last.version() + " published no sources: how its deprecated elements were covered is"
                        + " unknown");
            } else {
                coverage = MigrationCheck.coverage(before, RemovalCheck.sources(last.sources()), last.classes(), rest);
            }
            for (RemovalCheck.Gone each : RemovalCheck.gone(released, build, subject.classpath())) {
                Element element = each.element();
                String change = each.changed() ? each.how().text() : "";
                // A member changed is still declared: the old one put back beside it would not compile.
                boolean stays = !each.changed() && element.kind() != Migrate.Kind.TYPE
                        && now.type(element.owner()).isPresent();
                if (RemovalCheck.listing(element, listed) != null) {
                    items.add(Item.unread(element, true, change, State.LISTED, "", false));
                } else if (!RemovalCheck.marked(element, before)) {
                    items.add(Item.unread(element, true, change, State.OPEN,
                            last.version() + " did not deprecate it for removal", stays));
                } else if (coverage == null) {
                    items.add(Item.unread(element, true, change, State.UNREAD, "", false));
                } else {
                    items.add(item(element, true, change, coverage, last.version(), stays));
                }
            }
        }
        return new Owed(last, pluginClass, items, notes);
    }

    private static Item item(Element element, boolean gone, String change, MigrationCheck.Coverage coverage,
                             String version, boolean stays) {
        Optional<OwnBody> body = coverage.body(element);
        State state;
        String why = "";
        if (element.dropped()) state = State.DROPPED;
        else if (coverage.rules().contains(MigrationCheck.Coverage.named(element))) state = State.RULE;
        else if (body.filter(OwnBody::serves).isPresent()) state = State.OWN_BODY;
        else if (coverage.covered(element)) state = State.WITH_TYPE;
        else {
            state = State.OPEN;
            String reason = body.map(each -> "its own body cannot stand for a rule: " + each.problem())
                    .orElse("no @Migrate rule");
            why = gone ? version + " deprecated it with " + reason : reason;
        }
        String file = gone ? null : body.map(each -> each.file().toString().replace('\\', '/')).orElse(null);
        OwnBody.Rule rule = gone ? null : body.map(OwnBody::rule).orElse(null);
        return new Item(element.kind(), element.owner(), element.name(), element.params(), element.display(), gone,
                change, state, why, file, rule, gone && state == State.OPEN && stays);
    }
}
