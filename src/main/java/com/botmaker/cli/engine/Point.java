// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.LibraryType;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A fact about a type's calls that its signatures cannot say, pointed out by the plugin's author and written by
 * {@link GlueEdits#point} as the step of the type's {@code CallSchema} of the same name: {@code plugin fix --point
 * exclusive Button Button::hold Button::gesture}. One record per schema step; the calls are the library's members.
 */
public sealed interface Point {

    /** The binary name of the type whose schema takes the step. */
    String owner();

    /** The {@code CallSchema} step that states it. */
    String step();

    /** The step's calls, in its order. */
    List<LibraryMember> calls();

    /** Setting one of {@code calls} takes the others off. */
    record Exclusive(String owner, List<LibraryMember> calls) implements Point {
        public String step() {
            return "exclusive";
        }
    }

    /** The first call is written after the rest, and goes when they are gone. */
    record After(String owner, List<LibraryMember> calls) implements Point {
        public String step() {
            return "after";
        }
    }

    /** Setting the first call sets the rest. */
    record Implies(String owner, List<LibraryMember> calls) implements Point {
        public String step() {
            return "implies";
        }
    }

    /** One factory turns into the other, its arguments kept. */
    record Converts(String owner, List<LibraryMember> calls) implements Point {
        public String step() {
            return "converts";
        }
    }

    /** Setting the first call takes the rest off. */
    record ClearedOn(String owner, List<LibraryMember> calls) implements Point {
        public String step() {
            return "clearedOn";
        }
    }

    /** The schema steps a point is, as {@link #step()} names them, in the order a window offers them. */
    List<String> STEPS = List.of("exclusive", "after", "implies", "converts", "clearedOn");

    /**
     * The point {@code step} states on {@code owner}'s schema over {@code calls}, as a window builds one from what its
     * view lists ({@code PluginView.TypeView.members}, a call fact's step).
     *
     * @throws IllegalArgumentException a step not in {@link #STEPS}, or calls a point of that step cannot take
     */
    static Point of(String step, String owner, List<LibraryMember> calls) {
        if (calls.size() < 2 || step.equals("converts") && calls.size() != 2) {
            throw new IllegalArgumentException("'" + step + "' takes " + (step.equals("converts") ? "two calls"
                    : "two calls or more"));
        }
        return switch (step) {
            case "exclusive" -> new Exclusive(owner, calls);
            case "after" -> new After(owner, calls);
            case "implies" -> new Implies(owner, calls);
            case "converts" -> new Converts(owner, calls);
            case "clearedOn" -> new ClearedOn(owner, calls);
            default -> throw new IllegalArgumentException("no point step '" + step + "': steps " + STEPS);
        };
    }

    /** The words of {@code --point}, a kind, a type and its calls, as their names. */
    String KINDS = "exclusive, after, implies, converts, cleared-on";

    /**
     * Reads {@code words}: a kind, the type (its simple or binary name) and its calls, each {@code Type::name},
     * {@code name}, or the member as {@code plugin check} prints it when the name is overloaded.
     *
     * @throws IllegalArgumentException with the reason when a word names nothing, or more than one member
     */
    static Point parse(List<String> words, LibraryApi library) {
        if (words.size() < 3) {
            throw new IllegalArgumentException("a point is <kind> <type> <call>…, kinds " + KINDS);
        }
        // A shown edit prints the step's own name (clearedOn), so it reads back as the command's word.
        String kind = words.getFirst().equals("clearedOn") ? "cleared-on" : words.getFirst();
        if (!List.of("exclusive", "after", "implies", "converts", "cleared-on").contains(kind)) {
            throw new IllegalArgumentException("no point '" + kind + "': kinds " + KINDS);
        }
        LibraryType type = type(words.get(1), library);
        List<LibraryMember> calls = words.subList(2, words.size()).stream().map(w -> call(w, type, library)).toList();
        if (calls.size() < 2 || kind.equals("converts") && calls.size() != 2) {
            throw new IllegalArgumentException("'" + kind + "' takes " + (kind.equals("converts") ? "two calls"
                    : "two calls or more"));
        }
        return switch (kind) {
            case "exclusive" -> new Exclusive(type.name(), calls);
            case "after" -> new After(type.name(), calls);
            case "implies" -> new Implies(type.name(), calls);
            case "converts" -> new Converts(type.name(), calls);
            case "cleared-on" -> new ClearedOn(type.name(), calls);
            default -> throw new IllegalStateException("unreachable: " + kind);
        };
    }

    /**
     * The library member {@code word} names: {@code Type::name}, {@code Type::name(I)}, or the member as
     * {@code plugin check} prints it.
     *
     * @throws IllegalArgumentException with the reason when it names nothing, or more than one member
     */
    static LibraryMember member(String word, LibraryApi library) {
        int hash = word.indexOf('#');
        int colons = word.indexOf("::");
        if (hash < 0 && colons < 0) {
            throw new IllegalArgumentException("'" + word + "' names no member: write Type::name, or the member as"
                    + " plugin check prints it");
        }
        return call(word, type(word.substring(0, hash >= 0 ? hash : colons), library), library);
    }

    /** The binary name of the library type {@code word} names, by its simple or binary name. */
    static String typeName(String word, LibraryApi library) {
        return type(word, library).name();
    }

    private static LibraryType type(String word, LibraryApi library) {
        List<LibraryType> found = library.types().stream()
                .filter(t -> t.name().equals(word) || simpleName(t.name()).equals(word)).toList();
        if (found.size() != 1) {
            throw new IllegalArgumentException(found.isEmpty() ? "the library has no type '" + word + "'"
                    : "'" + word + "' is " + found.stream().map(LibraryType::name).collect(Collectors.joining(", "))
                    + ": give its binary name");
        }
        return found.getFirst();
    }

    private static LibraryMember call(String word, LibraryType type, LibraryApi library) {
        int hash = word.indexOf('#');
        int colons = word.indexOf("::");
        String rest = hash >= 0 ? word.substring(hash + 1) : colons >= 0 ? word.substring(colons + 2) : word;
        int paren = rest.indexOf('(');
        String name = paren < 0 ? rest : rest.substring(0, paren);
        String parameters = paren < 0 ? null : new Member("", name, rest.substring(paren)).parameters();
        // The member as check prints it names its owner; else the type's own declaration wins over a supertype's.
        String owner = hash >= 0 ? word.substring(0, hash) : null;
        List<LibraryMember> matching = library.types().stream().filter(t -> type.supertypes().contains(t.name()))
                .flatMap(t -> t.members().stream())
                .filter(m -> m.id().name().equals(name)
                        && (parameters == null || m.id().parameters().equals(parameters))
                        && (owner == null || m.id().owner().equals(owner)))
                .toList();
        List<LibraryMember> own = matching.stream().filter(m -> m.id().owner().equals(type.name())).toList();
        List<LibraryMember> found = own.isEmpty() || owner != null ? matching : own;
        if (found.size() != 1) {
            throw new IllegalArgumentException(found.isEmpty() && parameters != null
                    ? simpleName(type.name()) + " has no '" + name + "' taking " + parameters
                            + ": write its parameters as a JVM descriptor, (I) for an int, as plugin check prints it"
                    : found.isEmpty() ? simpleName(type.name()) + " has no public method '" + name + "'"
                    : "'" + word + "' is overloaded, name one as plugin check prints it: " + found.stream()
                            .map(m -> m.id().toString()).collect(Collectors.joining(", ")));
        }
        return found.getFirst();
    }

    /** {@code Button} of {@code com.acme.Button}, {@code Kind} of {@code com.acme.Button$Kind}. */
    static String simpleName(String binary) {
        return binary.substring(Math.max(binary.lastIndexOf('.'), binary.lastIndexOf('$')) + 1);
    }
}
