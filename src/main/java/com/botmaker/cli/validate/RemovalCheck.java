// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.cli.project.Poms;
import com.botmaker.cli.validate.PluginApi.Element;
import com.botmaker.cli.validate.PluginApi.Type;
import com.botmaker.plugin.api.meta.Migrate;

import java.io.IOException;
import java.lang.reflect.AccessFlag;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * {@link Check#REMOVALS} (2026-12-16): nothing a bot could name in the plugin's last release is gone from this one
 * unless that release announced it, deprecated for removal with a {@code @Migrate} rule, a body that is one or
 * {@link Migrate.Dropped}, or this release lists it in its pom's {@value #REMOVED}. A bot built on the last release
 * then always meets what replaces what it named.
 *
 * <p>An element is gone when the last release's jar has it and this one lacks it, by kind, owner, name and erased
 * parameter types: a member moved to a supertype is not gone, and neither is one whose return type alone changed, which
 * the upgrade retypes. A member made static, or no longer static, or public then and protected now, is still there and
 * breaks a bot all the same: it is held to the same rules, and worded as the change it is ({@link How}, 2026-12-25).
 * The plugin's own half and {@code internal} packages are left out on both sides, each side's by its own pom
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
        Release released = Release.read(last.classes());
        PluginApi before = released.api();
        List<Gone> gone = gone(released, Release.read(own), subject.classpath());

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
        for (Gone each : gone) {
            Element element = each.element();
            String names = listing(element, listed.keySet());
            if (names != null) {
                listed.put(names, true);
                continue;
            }
            if (!marked(element, before)) {
                open.add(each.display() + ", and " + last.version() + " did not deprecate it for removal."
                        + (each.changed() ? " Put it back as it was, and give its new form another name; or deprecate"
                        + " it as it was, with a @Migrate rule or @Migrate.Dropped, and change it in the release after"
                        : " Bring it back deprecated, with a @Migrate rule or @Migrate.Dropped, and delete it in the"
                        + " release after; or list it in the pom's <" + REMOVED + "> to remove it now"));
            } else if (coverage != null && !coverage.covered(element)) {
                open.add(each.display() + ", and " + last.version() + " deprecated it with no @Migrate"
                        + " rule, no body that is one and no @Migrate.Dropped: a bot meets nothing in its place. "
                        + (each.changed() ? "Put it back as it was, with one of them, and change it in the release"
                        + " after" : "List it in the pom's <" + REMOVED + "> to remove it so"));
            }
        }
        // A listing of a library type gone is LibraryRemovalCheck's: it removes something, from the library.
        for (Gone each : LibraryRemovalCheck.gone(subject)) {
            String names = listing(each.element(), listed.keySet());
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
            List<String> detail = new ArrayList<>(List.of(gone.size() + " element(s) of " + last.version() + " gone or"
                    + " changed, each announced or listed; " + last.version() + "'s sources jar could not be had, so its"
                    + " deprecation alone was taken as enough"));
            detail.addAll(unused);
            return CheckResult.warn(Check.REMOVALS, detail);
        }
        if (!unused.isEmpty()) return CheckResult.warn(Check.REMOVALS, unused);
        return CheckResult.pass(Check.REMOVALS, gone.isEmpty()
                ? "nothing " + last.version() + " offered a bot is gone"
                : gone.size() + " element(s) of " + last.version() + " gone or changed, each announced or listed");
    }

    /** How a bot's use of an element of the last release breaks. */
    enum How {
        GONE("is gone"),
        MADE_STATIC("was made static"),
        MADE_INSTANCE("is no longer static"),
        MADE_PROTECTED("was made protected");

        private final String text;

        How(String text) {
            this.text = text;
        }

        String text() {
            return text;
        }
    }

    /** An element of the last release, as that release declares it, that a bot's use breaks on, and how. */
    record Gone(Element element, How how) {

        /** Whether the element is still there, in another form. */
        boolean changed() {
            return how != How.GONE;
        }

        /** {@code a.Api#old(String) is gone}. */
        String display() {
            return element.display() + " " + how.text();
        }
    }

    /** One release's jar or classes directory: what it declares, and which of it a bot can name, by its own pom. */
    record Release(PluginApi api, List<Element> shown) {

        static Release read(Path entry) {
            PluginApi api = PluginApi.read(entry);
            return new Release(api, api.elements(MigrationCheck.bot(entry)));
        }
    }

    /**
     * What a bot could name in {@code before} that {@code now} lacks, or has in a form its use does not compile with: a
     * type gone said once, not again for each of its members, and a member a supertype of its owner still declares not
     * gone. {@code classpath} is this build's, its own entry first.
     */
    static List<Gone> gone(Release before, Release now, List<Path> classpath) {
        Map<String, Element> kept = new HashMap<>();
        now.shown().forEach(element -> kept.put(element.key(), element));
        Set<String> goneTypes = new HashSet<>();
        for (Element element : before.shown()) {
            if (element.kind() == Migrate.Kind.TYPE && !kept.containsKey(element.key())) goneTypes.add(element.owner());
        }
        Supertypes supertypes = new Supertypes(now.api(), classpath);
        List<Gone> gone = new ArrayList<>();
        for (Element element : before.shown()) {
            boolean type = element.kind() == Migrate.Kind.TYPE;
            if (!type && goneTypes.contains(element.owner())) continue;
            Element left = kept.get(element.key());
            if (left != null) {
                if (!type) change(element, left, before.api()).ifPresent(how -> gone.add(new Gone(element, how)));
                continue;
            }
            // Inherited in another form (Object's protected clone()), what the owner declared is gone all the same.
            boolean inherited = supertypes.declaration(element)
                    .filter(each -> change(element, each, before.api()).isEmpty()).isPresent();
            if (!inherited) gone.add(new Gone(element, How.GONE));
        }
        return gone;
    }

    /** What changed from {@code was} to {@code is}, one member in two releases, that a bot's use breaks on. */
    private static Optional<How> change(Element was, Element is, PluginApi before) {
        if (was.isStatic() != is.isStatic()) return Optional.of(is.isStatic() ? How.MADE_STATIC : How.MADE_INSTANCE);
        if (!was.isPublic() || is.isPublic()) return Optional.empty();
        // An abstract class's constructor is only ever called by a subclass, which a protected one serves too.
        boolean subclassed = was.kind() == Migrate.Kind.CONSTRUCTOR
                && before.type(was.owner()).filter(owner -> owner.is(AccessFlag.ABSTRACT)).isPresent();
        return subclassed ? Optional.empty() : Optional.of(How.MADE_PROTECTED);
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

    /**
     * Where a member its owner no longer declares is still there for a bot: a supertype of the owner, in this release,
     * on its classpath or in the JDK.
     */
    private static final class Supertypes {

        private static final String OBJECT = Object.class.getName();

        private final PluginApi now;
        private final List<Path> classpath;
        /** The rest of the classpath, read once and only when a supertype is not in this release's jar. */
        private PluginApi rest;

        Supertypes(PluginApi now, List<Path> classpath) {
            this.now = now;
            this.classpath = classpath;
        }

        /** The nearest supertype's declaration of {@code element}, a member. */
        Optional<Element> declaration(Element element) {
            if (element.kind() == Migrate.Kind.TYPE || element.kind() == Migrate.Kind.CONSTRUCTOR) {
                return Optional.empty();
            }
            Type owner = now.type(element.owner()).orElse(null);
            if (owner == null) return Optional.empty();
            Deque<String> next = new ArrayDeque<>(supertypes(owner));
            Set<String> seen = new HashSet<>();
            while (!next.isEmpty()) {
                String name = next.pop();
                if (!seen.add(name)) continue;
                Type type = now.type(name).or(() -> rest().flatMap(api -> api.type(name)))
                        .or(() -> PluginApi.platform(name)).orElse(null);
                if (type == null) continue;
                Optional<Element> declared = declared(type, element);
                if (declared.isPresent()) return declared;
                next.addAll(supertypes(type));
            }
            // Last, since every type has it and any other supertype overrides it; an interface's class file names it not.
            return PluginApi.platform(OBJECT).flatMap(type -> declared(type, element));
        }

        private static Optional<Element> declared(Type type, Element element) {
            // An interface's static method is called on the interface alone: no type inherits it.
            boolean uninherited = type.is(AccessFlag.INTERFACE) && element.kind() == Migrate.Kind.METHOD;
            return type.members().stream().filter(m -> m.kind() == element.kind() && m.name().equals(element.name())
                    && m.descriptor().equals(element.descriptor()) && m.visible() && !(uninherited && m.isStatic()))
                    .findFirst();
        }

        private static List<String> supertypes(Type type) {
            List<String> out = new ArrayList<>(type.interfaces());
            if (type.superName() != null && !type.superName().equals(OBJECT)) out.addFirst(type.superName());
            return out;
        }

        private Optional<PluginApi> rest() {
            if (classpath.size() < 2) return Optional.empty();
            if (rest == null) rest = PluginApi.read(classpath.subList(1, classpath.size()).toArray(Path[]::new));
            return Optional.of(rest);
        }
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
