// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.cli.validate.LastRelease.Library;
import com.botmaker.cli.validate.PluginApi.Element;
import com.botmaker.cli.validate.RemovalCheck.Gone;
import com.botmaker.cli.validate.RemovalCheck.Release;
import com.botmaker.plugin.api.meta.Migrate;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link Check#LIBRARY_REMOVALS} (2026-12-19): nothing a bot could name in the library the plugin's last release pinned
 * is gone from the one the build pins now unless the plugin says what replaces it. The library is plain (a library
 * {@code <name>} beside its plugin {@code <name>-plugin}, 24 §10): it carries no contract mark, so its moves are
 * answered in the plugin, by a {@code @Migrate} rule naming the element (by {@code name = "…"} when its type is gone
 * too), or by the pom's {@value RemovalCheck#REMOVED} listing a type gone.
 *
 * <p>Gone is {@link RemovalCheck#gone}'s: by kind, owner, name and erased parameter types, so a member whose
 * parameters changed is gone (reshaped), one moved to a supertype or whose return type alone changed is not. One made
 * static, or no longer static, or protected needs its rule too, as a change. The rules are read from the plugin's
 * sources the build is checked with ({@link MigrationCheck#sources}): the release a bot upgrades to is the one that
 * must carry them.
 */
final class LibraryRemovalCheck {

    private LibraryRemovalCheck() {}

    static CheckResult run(PluginSubject subject) {
        LastRelease last = subject.last();
        if (last.missing() != null) return CheckResult.skip(Check.LIBRARY_REMOVALS, last.missing());
        if (last.first()) return CheckResult.pass(Check.LIBRARY_REMOVALS, "a first release: nothing came before it");
        Library library = last.library();
        if (library == null) {
            return CheckResult.pass(Check.LIBRARY_REMOVALS, "the plugin names no library by the naming standard");
        }
        if (library.missing() != null) return CheckResult.skip(Check.LIBRARY_REMOVALS, library.missing());
        if (library.then() == null) {
            return CheckResult.pass(Check.LIBRARY_REMOVALS, last.version() + " pinned no " + library.name()
                    + ": nothing to compare");
        }
        List<Gone> gone = gone(subject);
        if (gone.isEmpty()) {
            return CheckResult.pass(Check.LIBRARY_REMOVALS, "nothing " + library.name() + " offered a bot at "
                    + last.version() + " is gone");
        }

        Set<String> listed;
        Map<String, String> sources;
        try {
            listed = new LinkedHashSet<>(RemovalCheck.removed(subject.pom()));
            sources = MigrationCheck.sources(subject.pom(), subject.classpath().getFirst());
        } catch (IOException e) {
            return CheckResult.skip(Check.LIBRARY_REMOVALS, "cannot read the plugin's pom or sources: "
                    + e.getMessage());
        }
        if (sources == null) {
            return CheckResult.skip(Check.LIBRARY_REMOVALS, gone.size() + " element(s) of " + library.name()
                    + " gone or changed since " + last.version() + ", and no sources beside the pom or the jar to read the"
                    + " plugin's @Migrate rules from");
        }
        // Rules only: a library element has no body in the plugin's sources, and the plain library no marks.
        Set<MigrationCheck.Named> rules = new HashSet<>();
        for (String source : sources.values()) rules.addAll(MigrationCheck.rules(source));
        MigrationCheck.Coverage coverage = new MigrationCheck.Coverage(PluginApi.read(library.then()), rules,
                List.of());
        List<String> open = new ArrayList<>();
        for (Gone each : gone) {
            Element element = each.element();
            if (RemovalCheck.listing(element, listed) != null || coverage.covered(element)) continue;
            open.add(each.display() + (each.changed() ? " in " : " from ") + library.name() + " since " + last.version() + ", and the"
                    + " plugin has no @Migrate rule for it: write " + skeleton(element) + " in the plugin, its body"
                    + " what a bot's use becomes"
                    + (element.kind() == Migrate.Kind.TYPE ? "; or list it in the pom's <" + RemovalCheck.REMOVED
                    + "> to remove it outright" : ""));
        }
        if (!open.isEmpty()) return CheckResult.fail(Check.LIBRARY_REMOVALS, open);
        return CheckResult.pass(Check.LIBRARY_REMOVALS, gone.size() + " element(s) of " + library.name() + " gone"
                + " or changed since " + last.version() + ", each with a rule or listed");
    }

    /**
     * What a bot could name in the library the last release pinned that the one pinned now lacks; none when either
     * cannot be had. {@link RemovalCheck} asks it too, so a {@value RemovalCheck#REMOVED} entry listing a library type
     * is not said to remove nothing.
     */
    static List<Gone> gone(PluginSubject subject) {
        LastRelease last = subject.last();
        Library library = last.library();
        if (library == null || library.then() == null || library.now() == null) return List.of();
        List<Path> classpath = new ArrayList<>(List.of(library.now()));
        subject.classpath().stream().filter(entry -> !entry.equals(library.now())).forEach(classpath::add);
        return RemovalCheck.gone(Release.read(library.then()), Release.read(library.now()), classpath);
    }

    /** The rule's signature to write, as {@code botmaker plugin migrate} would seed it. */
    private static String skeleton(Element element) {
        String owner = PluginApi.simpleName(element.owner());
        List<String> named = new ArrayList<>();
        for (int i = 0; i < element.params().size(); i++) named.add(element.params().get(i) + " p" + i);
        String params = String.join(", ", named);
        String self = element.isStatic() ? "" : "@Migrate.Self " + owner + " self";
        return switch (element.kind()) {
            case TYPE -> "@Migrate(name = \"" + element.owner().replace('$', '.') + "\", kind = Migrate.Kind.TYPE)";
            case FIELD -> "@Migrate(value = " + owner + ".class, kind = Migrate.Kind.FIELD) static … " + element.name()
                    + "(" + self + ")";
            case CONSTRUCTOR -> "@Migrate(value = " + owner + ".class, kind = Migrate.Kind.CONSTRUCTOR) static "
                    + owner + " create(" + params + ")";
            case METHOD -> "@Migrate(" + owner + ".class) static … " + element.name() + "("
                    + self + (self.isEmpty() || params.isEmpty() ? "" : ", ") + params + ")";
        };
    }
}
