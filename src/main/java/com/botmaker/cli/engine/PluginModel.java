// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.LibraryType;
import com.botmaker.cli.engine.LibraryApi.Role;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A plugin module and its library side by side: the library's surface by ClassGraph, the glue by {@code botmaker-java},
 * and their join as {@link Gap}s. A factory has a shape, a type a way back, an overload its own reference, a callable
 * type its palette entry; each one missing is a gap.
 *
 * <p>The engine runs no Maven: whoever reads a model resolves the library's entry and the classpath first, as
 * {@code plugin validate} does.
 *
 * @param noLibrary why the plugin has no library to compare (basics-plugin's is the JDK), empty when it has one: its
 *                  glue is still read, and it has no gap
 * @param byDesign  whether its pom says it has none, so that none found is no mistake
 */
public record PluginModel(LibraryApi library, Glue glue, Path module, List<String> classpath, String noLibrary,
                          boolean byDesign) {

    public PluginModel {
        noLibrary = noLibrary == null ? "" : noLibrary;
    }

    /**
     * Reads {@code pluginModule}'s {@code src/main/java} against its library.
     *
     * @param library   the library's jar or class directory
     * @param classpath everything else the plugin's sources compile against
     */
    public static PluginModel read(Path pluginModule, Path library, List<Path> classpath) {
        List<String> bound = Stream.concat(Stream.of(library), classpath.stream()).map(Path::toString).toList();
        return new PluginModel(LibraryApi.read(library), Glue.read(sources(pluginModule), bound), pluginModule,
                bound, "", false);
    }

    /** Reads {@code pluginModule}'s glue with no library beside it, {@code why} saying so. */
    public static PluginModel withoutLibrary(Path pluginModule, List<Path> classpath, String why, boolean byDesign) {
        List<String> bound = classpath.stream().map(Path::toString).toList();
        return new PluginModel(new LibraryApi(List.of()), Glue.read(sources(pluginModule), bound), pluginModule,
                bound, why, byDesign);
    }

    /** The plugin's sources, {@code src/main/java}, which {@link GlueEdits} writes into. */
    static Path sources(Path pluginModule) {
        return pluginModule.resolve("src/main/java");
    }

    /** The library type of that binary name. */
    Optional<LibraryType> type(String name) {
        return library.types().stream().filter(t -> t.name().equals(name)).findFirst();
    }

    /** Every gap, type by type in name order, a type's own gaps before its members'. */
    public List<Gap> gaps() {
        List<Gap> gaps = new ArrayList<>();
        library.types().stream().sorted(Comparator.comparing(LibraryType::name)).forEach(type -> gaps(type, gaps));
        return List.copyOf(gaps);
    }

    private void gaps(LibraryType type, List<Gap> gaps) {
        boolean declared = glue.declared().contains(type.name());
        boolean offered = glue.offered().contains(type.name());
        // An enum's constants are written by the host unaided, so its factories ask for no shape.
        boolean unreadable = !declared && !offered && !type.isEnum() && type.members().stream()
                .anyMatch(m -> m.role() == Role.FACTORY && !hidden(type, m));
        if (unreadable) {
            gaps.add(new Gap(GapKind.UNREADABLE_TYPE, Member.type(type.name()),
                    "a bot builds it by a factory, and no type declaration names it"));
        }
        if (!offered && type.members().stream().anyMatch(m -> m.role() == Role.STATIC && !hidden(type, m)
                && !named(type, m, glue.paletteNamed()))) {
            gaps.add(new Gap(GapKind.NOT_IN_PALETTE, Member.type(type.name()),
                    "a bot calls its static methods, and the palette neither offers nor hides it"));
        }
        for (LibraryMember member : type.members()) {
            if (hidden(type, member)) {
                continue;
            }
            boolean referenced = named(type, member, glue.referenced());
            boolean reached = referenced || named(type, member, glue.called());
            switch (member.role()) {
                case FACTORY -> {
                    if (!unreadable && !type.isEnum() && (declared ? !named(type, member, glue.shapes()) : !reached)) {
                        gaps.add(new Gap(GapKind.UNSHAPED_FACTORY, member.id(), declared
                                ? "a factory of a declared type its declaration does not write by"
                                : "a factory the glue neither names nor calls"));
                    }
                }
                case BUILDER -> {
                    if (!declared && !reached) {
                        gaps.add(new Gap(GapKind.UNSHAPED_BUILDER, member.id(),
                                "a chain step of an undeclared type the glue neither names nor calls"));
                    }
                }
                case STATIC, ACTION -> {
                    if (!reached && overloadReached(type, member)) {
                        gaps.add(new Gap(GapKind.NO_REF, member.id(),
                                "an overload of a method the glue names, itself named nowhere"));
                    }
                }
                case READER -> {
                }
            }
        }
    }

    private boolean overloadReached(LibraryType type, LibraryMember member) {
        return type.members().stream().anyMatch(other -> other != member
                && other.id().name().equals(member.id().name())
                && (named(type, other, glue.referenced()) || named(type, other, glue.called())));
    }

    /** Whether {@code names} holds the member, declared on the type or on any of its supertypes. */
    private static boolean named(LibraryType type, LibraryMember member, Set<Member> names) {
        Member id = member.id();
        return names.stream().anyMatch(n -> type.supertypes().contains(n.owner()) && n.name().equals(id.name())
                && n.parameters().equals(id.parameters()));
    }

    /** Whether the palette hides it: by its type and name, as {@code PaletteSteps.hidden} looks it up. */
    boolean hidden(LibraryType type, LibraryMember member) {
        return glue.hidden().contains(type.name() + "#" + member.id().name());
    }
}
