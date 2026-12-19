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

    public static GapKind fromId(String id) {
        return Arrays.stream(values()).filter(k -> k.id.equals(id)).findFirst().orElse(UNKNOWN);
    }
}
