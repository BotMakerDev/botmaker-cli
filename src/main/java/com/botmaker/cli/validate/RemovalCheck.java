// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.cli.project.Poms;
import com.botmaker.cli.validate.PluginApi.Element;
import com.botmaker.cli.validate.PluginApi.Type;
import com.botmaker.plugin.api.meta.Migrate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * {@link Check#REMOVALS} (2026-12-16): nothing a bot could name in the plugin's last release is gone from this one
 * unless that release announced it, deprecated for removal with a {@code @Migrate} rule, a body that is one or
 * {@link Migrate.Dropped}, or this release lists it in its pom's {@value #REMOVED}. A bot built on the last release
 * then always meets what replaces what it named.
 *
 * <p>An element is gone when the last release's jar has it and this one lacks it, by kind, owner, name and erased
 * parameter types: a member moved to a supertype is not gone, and neither is one whose return type alone changed, which
 * the upgrade retypes. The plugin's own half and {@code internal} packages are left out on both sides
 * ({@link MigrationCheck#bot}).
 */
final class RemovalCheck {

    /**
     * The pom property listing what this release removes outright: binary names of types, or packages ending in
     * {@code .*} (the package and those below it), separated by spaces or commas. In the jar's pom, so the catalog's
     * check reads the same list.
     */
    static final String REMOVED = "botmaker.removed";

    private RemovalCheck() {}

    static CheckResult run(PluginSubject subject) {
        LastRelease last = subject.last();
        if (last.missing() != null) return CheckResult.skip(Check.REMOVALS, last.missing());
        if (last.first()) return CheckResult.pass(Check.REMOVALS, "a first release: nothing came before it");
        Path own = subject.classpath().getFirst();
        Predicate<String> bot = MigrationCheck.bot(own);
        PluginApi before = PluginApi.read(last.classes());
        PluginApi now = PluginApi.read(own);
        List<Element> gone = gone(before, now, bot, subject.classpath());

        Map<String, Boolean> listed = new LinkedHashMap<>();
        try {
            for (String name : removed(subject.pom())) listed.put(name, false);
        } catch (IOException e) {
            return CheckResult.fail(Check.REMOVALS, "cannot read " + REMOVED + " from " + subject.pom() + ": "
                    + e.getMessage());
        }
        MigrationCheck.Coverage coverage;
        try {
            coverage = last.sources() == null ? null : MigrationCheck.coverage(before, sources(last.sources()),
                    last.classes(), subject.classpath().subList(1, subject.classpath().size()));
        } catch (IOException e) {
            return CheckResult.skip(Check.REMOVALS, "cannot read " + last.version() + "'s sources: " + e.getMessage());
        }

        List<String> open = new ArrayList<>();
        for (Element element : gone) {
            String names = listing(element, listed.keySet());
            if (names != null) {
                listed.put(names, true);
                continue;
            }
            if (!marked(element, before)) {
                open.add(element.display() + " is gone, and " + last.version() + " did not deprecate it for removal."
                        + " Bring it back deprecated, with a @Migrate rule or @Migrate.Dropped, and delete it in the"
                        + " release after; or list it in the pom's <" + REMOVED + "> to remove it now");
            } else if (coverage != null && !coverage.covered(element)) {
                open.add(element.display() + " is gone, and " + last.version() + " deprecated it with no @Migrate"
                        + " rule, no body that is one and no @Migrate.Dropped: a bot meets nothing in its place. List"
                        + " it in the pom's <" + REMOVED + "> to remove it so");
            }
        }
        // A listing of a library type gone is LibraryRemovalCheck's: it removes something, from the library.
        for (Element element : LibraryRemovalCheck.gone(subject)) {
            String names = listing(element, listed.keySet());
            if (names != null) listed.put(names, true);
        }
        // The library's two jars not had: a listing may be of one of its types, so none is called stale.
        boolean unread = last.library() != null && last.library().missing() != null;
        List<String> unused = unread ? List.of() : listed.entrySet().stream().filter(e -> !e.getValue())
                .map(e -> "<" + REMOVED + "> names " + e.getKey() + ", which removes nothing since " + last.version()
                        + ": take it out").toList();
        if (!open.isEmpty()) {
            List<String> detail = new ArrayList<>(open);
            detail.addAll(unused);
            return CheckResult.fail(Check.REMOVALS, detail);
        }
        // No sources jar, or one that could not be fetched: the deprecation alone is taken, and said louder than a pass.
        if (coverage == null && !gone.isEmpty()) {
            List<String> detail = new ArrayList<>(List.of(gone.size() + " element(s) of " + last.version() + " gone,"
                    + " each announced or listed; " + last.version() + "'s sources jar could not be had, so its"
                    + " deprecation alone was taken as enough"));
            detail.addAll(unused);
            return CheckResult.warn(Check.REMOVALS, detail);
        }
        if (!unused.isEmpty()) return CheckResult.warn(Check.REMOVALS, unused);
        return CheckResult.pass(Check.REMOVALS, gone.isEmpty()
                ? "nothing " + last.version() + " offered a bot is gone"
                : gone.size() + " element(s) of " + last.version() + " gone, each announced or listed");
    }

    /**
     * What a bot could name in {@code before} that {@code now} lacks: a type gone said once, not again for each of its
     * members, and a member a supertype of its owner still declares not gone.
     */
    static List<Element> gone(PluginApi before, PluginApi now, Predicate<String> bot, List<Path> classpath) {
        Set<String> kept = new HashSet<>();
        now.elements(bot).forEach(element -> kept.add(element.key()));
        List<Element> gone = new ArrayList<>();
        Set<String> goneTypes = new HashSet<>();
        for (Element element : before.elements(bot)) {
            if (kept.contains(element.key())) continue;
            if (element.kind() == Migrate.Kind.TYPE) goneTypes.add(element.owner());
            gone.add(element);
        }
        gone.removeIf(element -> element.kind() != Migrate.Kind.TYPE && goneTypes.contains(element.owner()));
        Supertypes supertypes = new Supertypes(now, classpath);
        if (!gone.isEmpty()) gone.removeIf(supertypes::declare);
        return gone;
    }

    /** Whether the last release marked {@code element} for removal, itself or a type it is in. */
    static boolean marked(Element element, PluginApi before) {
        return element.forRemoval() || before.around(element).stream().anyMatch(Type::forRemoval);
    }

    /**
     * The entry of {@code names} that lists {@code element}, a type gone: itself, a type it is in, or a package it is
     * in. A member gone from a type that stays is never listed, so a listing cannot hide what it did not remove.
     */
    static String listing(Element element, Set<String> names) {
        if (element.kind() != Migrate.Kind.TYPE) return null;
        String owner = element.owner();
        for (String name : names) {
            if (name.endsWith(".*")) {
                String pkg = name.substring(0, name.length() - 2);
                if (owner.startsWith(pkg + ".")) return name;
            } else if (owner.equals(name) || owner.startsWith(name + "$") || owner.replace('$', '.').equals(name)) {
                return name;
            }
        }
        return null;
    }

    /** Whether a gone member is still there for a bot, declared by a supertype of its owner. */
    private static final class Supertypes {

        private final PluginApi now;
        private final List<Path> classpath;
        /** The rest of the classpath, read once and only when a supertype is not in this release's jar. */
        private PluginApi rest;

        Supertypes(PluginApi now, List<Path> classpath) {
            this.now = now;
            this.classpath = classpath;
        }

        boolean declare(Element element) {
            if (element.kind() == Migrate.Kind.TYPE || element.kind() == Migrate.Kind.CONSTRUCTOR) return false;
            Type owner = now.type(element.owner()).orElse(null);
            if (owner == null) return false;
            Deque<String> next = new ArrayDeque<>(supertypes(owner));
            Set<String> seen = new LinkedHashSet<>();
            while (!next.isEmpty()) {
                String name = next.pop();
                if (!seen.add(name)) continue;
                Type type = now.type(name).or(() -> rest().flatMap(api -> api.type(name))).orElse(null);
                if (type == null) continue;
                boolean declares = type.members().stream().anyMatch(m -> m.kind() == element.kind()
                        && m.name().equals(element.name()) && m.descriptor().equals(element.descriptor())
                        && m.visible());
                if (declares) return true;
                next.addAll(supertypes(type));
            }
            return false;
        }

        private Optional<PluginApi> rest() {
            if (classpath.size() < 2) return Optional.empty();
            if (rest == null) rest = PluginApi.read(classpath.subList(1, classpath.size()).toArray(Path[]::new));
            return Optional.of(rest);
        }
    }

    private static List<String> supertypes(Type type) {
        List<String> out = new ArrayList<>(type.interfaces());
        if (type.superName() != null && !type.superName().equals("java.lang.Object")) out.addFirst(type.superName());
        return out;
    }

    /** The names {@value #REMOVED} lists in {@code pom}, as written; none without a pom. */
    static List<String> removed(Path pom) throws IOException {
        if (pom == null) return List.of();
        String value = Poms.properties(pom).getOrDefault(REMOVED, "");
        return Stream.of(value.split("[\\s,]+")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    /** The {@code .java} texts of a sources jar or directory. */
    static Map<String, String> sources(Path sources) throws IOException {
        if (!Files.isDirectory(sources)) return MigrationCheck.jarSources(sources);
        Map<String, String> texts = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(sources)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                texts.put(sources.relativize(file).toString().replace('\\', '/'), Files.readString(file));
            }
        }
        return texts;
    }
}
