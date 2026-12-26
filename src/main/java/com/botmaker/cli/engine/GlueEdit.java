// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * An edit of a plugin's glue (2026-12-19, plan {@code 2026-12-19-plugin-project.md} phase 3): what the plugin's author
 * decides about a member or a type, written by {@link GlueEdits#apply} through JDT trees, or a line of
 * {@link CheckFile#PATH}; since phase 6 also one gap's fix ({@link Fix}) and a call fact ({@link AddFact}), so a window
 * sends every change as edits. Each is idempotent: applied to glue that says it already, it writes nothing.
 * {@code plugin fix --edit <kind> <words>…} and the core's {@code plugin_engine {action: edit}} read one by
 * {@link #parse}; a window builds the records from its model.
 */
public sealed interface GlueEdit {

    /** What an edit does, as {@code --edit} names it. */
    enum Kind {
        HIDE("hide", "Hide from the palette", "<member> [why…]"),
        SHOW("show", "Show in the palette", "<member>"),
        LABEL("label", "Label in the palette", "<member> <label…>"),
        LEAD("lead", "Lead its overloads", "<member>"),
        ENTRY_POINT("entry-point", "Entry point", "<member> on|off"),
        FILLS("fills", "A value the bot fills in", "<factory> [label…]"),
        OFFER("offer", "Offer in the palette", "<type> <category>"),
        DROP("drop", "Drop from the palette", "<type>"),
        ADD_SHAPE("add-shape", "Add a shape", "<factory>"),
        REMOVE_SHAPE("remove-shape", "Remove a shape", "<factory>"),
        REMOVE_FACT("remove-fact", "Remove a call fact", "<point kind> <type> <call>…"),
        ADD_FACT("add-fact", "Add a call fact", "<point kind> <type> <call>…"),
        FIX("fix", "Fix a gap", "<gap kind> <member|type>"),
        DISMISS("dismiss", "Dismiss a gap", "<member|type> <reason…>"),
        UNDISMISS("undismiss", "Take a dismissal back", "<member|type>"),
        UNKNOWN("unknown", "Unknown", "");

        private final String id;
        private final String displayName;
        private final String words;

        Kind(String id, String displayName, String words) {
            this.id = id;
            this.displayName = displayName;
            this.words = words;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        /** The words {@code --edit} takes after the kind. */
        public String words() {
            return words;
        }

        public static Kind fromId(String id) {
            return Arrays.stream(values()).filter(k -> k.id.equals(id)).findFirst().orElse(UNKNOWN);
        }
    }

    /** Every kind with its words, for a usage line. */
    String KINDS = Arrays.stream(Kind.values()).filter(k -> k != Kind.UNKNOWN)
            .map(k -> k.id() + " " + k.words()).collect(Collectors.joining("; "));

    Kind kind();

    /** The edit as {@code --edit} words it, its member as a person writes it. */
    String shown();

    /** The binary name of the type the edit is about: the plugin window's <i>last edited</i> order. */
    default String type() {
        return switch (this) {
            case Hide e -> e.member().owner();
            case Show e -> e.member().owner();
            case Label e -> e.member().owner();
            case Lead e -> e.member().owner();
            case EntryPoint e -> e.member().owner();
            case Fills e -> e.factory().owner();
            case Offer e -> e.owner();
            case Drop e -> e.owner();
            case AddShape e -> e.factory().owner();
            case RemoveShape e -> e.factory().owner();
            case RemoveFact e -> e.point().owner();
            case AddFact e -> e.point().owner();
            case Fix e -> e.gap().member().owner();
            case Dismiss e -> e.member().owner();
            case Undismiss e -> e.member().owner();
        };
    }

    /** Keeps the member's name out of the palette ({@code hidden}), {@code why} in the author's words, blank for none. */
    record Hide(Member member, String why) implements GlueEdit {
        public Hide {
            Objects.requireNonNull(member, "member");
            why = why == null ? "" : why.strip();
        }

        public Kind kind() {
            return Kind.HIDE;
        }

        public String shown() {
            return "hide " + person(member);
        }
    }

    /** Takes every {@code hidden} step of the member's name out. */
    record Show(Member member) implements GlueEdit {
        public Show {
            Objects.requireNonNull(member, "member");
        }

        public Kind kind() {
            return Kind.SHOW;
        }

        public String shown() {
            return "show " + person(member);
        }
    }

    /** What the member's name reads as in the palette ({@code label}). */
    record Label(Member member, String label) implements GlueEdit {
        public Label {
            Objects.requireNonNull(member, "member");
            if (label == null || label.isBlank()) {
                throw new IllegalArgumentException("a label is not blank");
            }
            label = label.strip();
        }

        public Kind kind() {
            return Kind.LABEL;
        }

        public String shown() {
            return "label " + person(member) + " " + label;
        }
    }

    /** This overload leads its name ({@code byDefault}); another overload that led no longer does. */
    record Lead(Member member) implements GlueEdit {
        public Lead {
            Objects.requireNonNull(member, "member");
        }

        public Kind kind() {
            return Kind.LEAD;
        }

        public String shown() {
            return "lead " + person(member);
        }
    }

    /** The member's name offered only in {@code main} ({@code entryPoint}), or no longer. */
    record EntryPoint(Member member, boolean on) implements GlueEdit {
        public EntryPoint {
            Objects.requireNonNull(member, "member");
        }

        public Kind kind() {
            return Kind.ENTRY_POINT;
        }

        public String shown() {
            return "entry-point " + person(member) + (on ? " on" : " off");
        }
    }

    /** The factory's type is a value the bot fills in ({@code fills}), its pill saying {@code label}, blank its name. */
    record Fills(Member factory, String label) implements GlueEdit {
        public Fills {
            Objects.requireNonNull(factory, "factory");
            label = label == null ? "" : label.strip();
        }

        public Kind kind() {
            return Kind.FILLS;
        }

        public String shown() {
            return "fills " + person(factory) + (label.isEmpty() ? "" : " " + label);
        }
    }

    /** Offers the type in the palette ({@code offer}), filed under the category of that id. */
    record Offer(String owner, String category) implements GlueEdit {
        public Offer {
            Objects.requireNonNull(owner, "owner");
            if (category == null || category.isBlank()) {
                throw new IllegalArgumentException("an offer names its category");
            }
            category = category.strip();
        }

        public Kind kind() {
            return Kind.OFFER;
        }

        public String shown() {
            return "offer " + Point.simpleName(owner) + " " + category;
        }
    }

    /** Takes the type's {@code offer} out of the palette. */
    record Drop(String owner) implements GlueEdit {
        public Drop {
            Objects.requireNonNull(owner, "owner");
        }

        public Kind kind() {
            return Kind.DROP;
        }

        public String shown() {
            return "drop " + Point.simpleName(owner);
        }
    }

    /** A shape by this factory: a part declared by it, as a gap's fix writes one. */
    record AddShape(Member factory) implements GlueEdit {
        public AddShape {
            Objects.requireNonNull(factory, "factory");
        }

        public Kind kind() {
            return Kind.ADD_SHAPE;
        }

        public String shown() {
            return "add-shape " + person(factory);
        }
    }

    /** Takes the shape by this factory out: its step, or the part declared by it alone. */
    record RemoveShape(Member factory) implements GlueEdit {
        public RemoveShape {
            Objects.requireNonNull(factory, "factory");
        }

        public Kind kind() {
            return Kind.REMOVE_SHAPE;
        }

        public String shown() {
            return "remove-shape " + person(factory);
        }
    }

    /** Takes the step stating {@code point} off its type's {@code CallSchema}. */
    record RemoveFact(Point point) implements GlueEdit {
        public RemoveFact {
            Objects.requireNonNull(point, "point");
        }

        public Kind kind() {
            return Kind.REMOVE_FACT;
        }

        public String shown() {
            return "remove-fact " + point.step().id() + " " + Point.simpleName(point.owner()) + " "
                    + point.calls().stream()
                    .map(c -> person(c.id())).collect(Collectors.joining(" "));
        }
    }

    /**
     * States {@code point} as its step on the type's {@code CallSchema} ({@link GlueEdits#point}), as
     * {@code plugin fix --point} does: a window's <em>+ fact</em>.
     */
    record AddFact(Point point) implements GlueEdit {
        public AddFact {
            Objects.requireNonNull(point, "point");
        }

        public Kind kind() {
            return Kind.ADD_FACT;
        }

        public String shown() {
            return "add-fact " + point.step().id() + " " + Point.simpleName(point.owner()) + " "
                    + point.calls().stream()
                    .map(c -> person(c.id())).collect(Collectors.joining(" "));
        }
    }

    /**
     * Writes one gap's fix ({@link GlueEdits#fix}), as {@code plugin fix <member>} does for that gap alone: a window's
     * <em>Fix</em> on a gap's row. Its {@code why} is not read.
     */
    record Fix(Gap gap) implements GlueEdit {
        public Fix {
            Objects.requireNonNull(gap, "gap");
        }

        public Kind kind() {
            return Kind.FIX;
        }

        public String shown() {
            return "fix " + gap.kind().id() + " " + person(gap.member());
        }
    }

    /** A line of {@link CheckFile#PATH}: the member's gaps are no gaps, for {@code reason}. */
    record Dismiss(Member member, String reason) implements GlueEdit {
        public Dismiss {
            Objects.requireNonNull(member, "member");
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("a dismissal gives its reason");
            }
            reason = reason.strip().replaceAll("\\s+", " ");
        }

        public Kind kind() {
            return Kind.DISMISS;
        }

        public String shown() {
            return "dismiss " + member;
        }
    }

    /** Takes every line of {@link CheckFile#PATH} naming the member out. */
    record Undismiss(Member member) implements GlueEdit {
        public Undismiss {
            Objects.requireNonNull(member, "member");
        }

        public Kind kind() {
            return Kind.UNDISMISS;
        }

        public String shown() {
            return "undismiss " + member;
        }
    }

    /**
     * Reads {@code words}: a kind's id, then its words ({@link Kind#words}). A member is {@code Type::name}, or as
     * {@code plugin check} prints it when the name is overloaded; a type its simple or binary name.
     *
     * @throws IllegalArgumentException with the reason when the words name no edit, or nothing of the library
     */
    static GlueEdit parse(List<String> words, LibraryApi library) {
        if (words.isEmpty()) {
            throw new IllegalArgumentException("an edit is <kind> <words>…: " + KINDS);
        }
        Kind kind = Kind.fromId(words.getFirst());
        List<String> rest = words.subList(1, words.size());
        int least = switch (kind) {
            case ENTRY_POINT, OFFER, DISMISS, LABEL, FIX -> 2;
            case REMOVE_FACT, ADD_FACT -> 3;
            default -> 1;
        };
        if (kind == Kind.UNKNOWN) {
            throw new IllegalArgumentException("no edit '" + words.getFirst() + "': " + KINDS);
        }
        if (rest.size() < least || least == 1 && rest.size() > 1 && !takesText(kind)
                || kind == Kind.ENTRY_POINT && rest.size() != 2 || kind == Kind.OFFER && rest.size() != 2
                || kind == Kind.FIX && rest.size() != 2) {
            throw new IllegalArgumentException(kind.id() + " takes " + kind.words());
        }
        String first = rest.getFirst();
        String text = String.join(" ", rest.subList(1, rest.size()));
        return switch (kind) {
            case HIDE -> new Hide(Point.member(first, library).id(), text);
            case SHOW -> new Show(Point.member(first, library).id());
            case LABEL -> new Label(Point.member(first, library).id(), text);
            case LEAD -> new Lead(Point.member(first, library).id());
            case ENTRY_POINT -> {
                if (!List.of("on", "off").contains(rest.get(1))) {
                    throw new IllegalArgumentException("entry-point takes on or off, not '" + rest.get(1) + "'");
                }
                yield new EntryPoint(Point.member(first, library).id(), rest.get(1).equals("on"));
            }
            case FILLS -> new Fills(Point.member(first, library).id(), text);
            case OFFER -> new Offer(Point.typeName(first, library), rest.get(1));
            case DROP -> new Drop(Point.typeName(first, library));
            case ADD_SHAPE -> new AddShape(Point.member(first, library).id());
            case REMOVE_SHAPE -> new RemoveShape(Point.member(first, library).id());
            case REMOVE_FACT -> new RemoveFact(Point.parse(rest, library));
            case ADD_FACT -> new AddFact(Point.parse(rest, library));
            case FIX -> {
                GapKind gap = GapKind.fromId(first);
                if (gap == GapKind.UNKNOWN) {
                    throw new IllegalArgumentException("no gap kind '" + first + "'");
                }
                yield new Fix(new Gap(gap, memberOrType(rest.get(1), library), ""));
            }
            case DISMISS -> new Dismiss(memberOrType(first, library), text);
            case UNDISMISS -> new Undismiss(memberOrType(first, library));
            case UNKNOWN -> throw new IllegalStateException("unreachable");
        };
    }

    private static boolean takesText(Kind kind) {
        return kind == Kind.HIDE || kind == Kind.FILLS;
    }

    private static Member memberOrType(String word, LibraryApi library) {
        return word.contains("::") || word.contains("#") ? Point.member(word, library).id()
                : Member.type(Point.typeName(word, library));
    }

    /** {@code Greeting::to}, as a person writes it; a type its simple name. */
    private static String person(Member member) {
        return member.isType() ? Point.simpleName(member.owner())
                : Point.simpleName(member.owner()) + "::" + member.name();
    }
}
