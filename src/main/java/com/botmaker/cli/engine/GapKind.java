// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Arrays;

/** What a {@link Gap} says is missing from a plugin's glue for one member or type of its library. */
public enum GapKind {

    /**
     * A public factory of the library no glue reaches: of a declared type, one its declaration does not write by (its
     * shape, {@code writtenAs(Owner::factory)}); of any other type, one the glue neither names nor calls.
     */
    UNSHAPED_FACTORY("unshaped-factory", "Factory with no shape"),

    /**
     * A chain step of an undeclared type the glue neither names nor calls. A declared type's steps need none: the
     * host reads a bot's chain by calling them.
     */
    UNSHAPED_BUILDER("unshaped-builder", "Chain step with no shape"),

    /**
     * A type a bot builds by a static factory that no declaration names ({@code PluginType.value},
     * {@code ComponentType.part}, {@code CallSchema.of}), so Studio cannot read one back. Constructors are not read
     * yet, nor enums, whose constants the host writes unaided.
     */
    UNREADABLE_TYPE("unreadable-type", "Type Studio cannot read back"),

    /**
     * An overload of a method the glue names, itself named nowhere: each overload needs its own {@code Ref}. Only a
     * static or instance method that is no factory, chain step or reader; those have gaps of their own or need none.
     */
    NO_REF("no-ref", "Overload with no Ref"),

    /** A type a bot calls static methods of, which the palette neither offers nor hides. */
    NOT_IN_PALETTE("not-in-palette", "Not in the palette"),

    UNKNOWN("unknown", "Unknown");

    private final String id;
    private final String displayName;

    GapKind(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** How much a gap of this kind matters (spec {@code 2026-12-19-plugin-window-guidance-design.md} decision 2). */
    public GapStatus status() {
        return switch (this) {
            case UNREADABLE_TYPE, UNSHAPED_FACTORY, UNSHAPED_BUILDER -> GapStatus.PROBLEM;
            case NO_REF -> GapStatus.SUGGESTION;
            case NOT_IN_PALETTE -> GapStatus.CHOICE;
            case UNKNOWN -> GapStatus.UNKNOWN;
        };
    }

    /** What a bot's author meets while a gap of this kind stays open: the plugin window's <i>Why?</i>. */
    public String whyItMatters() {
        return switch (this) {
            case UNSHAPED_FACTORY -> "A bot that calls it cannot be edited as blocks: Studio shows the call as Java"
                    + " text, which the bot's author can only type.";
            case UNSHAPED_BUILDER -> "A chain with this step cannot be edited as blocks: Studio shows the whole chain"
                    + " as Java text.";
            case UNREADABLE_TYPE -> "Studio cannot read a value of this type back from the bot, so its slot shows Java"
                    + " text and no editor.";
            case NO_REF -> "The palette, the run's trace and the plugin's tools cannot tell this overload from the"
                    + " others. Nothing breaks.";
            case NOT_IN_PALETTE -> "The bot's author finds it only by typing it, not in the palette. Offering it and"
                    + " keeping it hidden are both right.";
            case UNKNOWN -> "";
        };
    }

    public static GapKind fromId(String id) {
        return Arrays.stream(values()).filter(k -> k.id.equals(id)).findFirst().orElse(UNKNOWN);
    }
}
