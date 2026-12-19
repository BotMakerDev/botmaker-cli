// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Arrays;

/**
 * A kind of glue a plugin writes about its library (plan {@code 2026-12-19-plugin-project.md} phase 4): the tabs of the
 * plugin window by kind. The first four are the engine's to edit; values and windows are read-only, shown with their
 * line in the plugin's code.
 */
public enum GlueKind {

    /** A type's declaration and its shapes ({@code PluginType.value}, {@code writtenAs}, {@code builtBy}, …). */
    TYPES("types", "Types", true),
    /** The palette step: offers, hidden names, labels, leads, entry points, fills. */
    PALETTE("palette", "Palette", true),
    /** The {@code Ref} constants. */
    REFS("refs", "Refs", true),
    /** The facts of a type's calls ({@code CallSchema}). */
    CALL_FACTS("call-facts", "Call facts", true),
    /** Managed values and pools. */
    VALUES("values", "Values", false),
    /** Windows, the toolbar, editors and every other declared surface. */
    WINDOWS("windows", "Windows & toolbar", false),
    UNKNOWN("unknown", "Unknown", false);

    private final String id;
    private final String displayName;
    private final boolean editable;

    GlueKind(String id, String displayName, boolean editable) {
        this.id = id;
        this.displayName = displayName;
        this.editable = editable;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** Whether the window edits this kind; the others jump to their line in the code. */
    public boolean editable() {
        return editable;
    }

    /** The kind of glue a gap asks for. */
    public static GlueKind of(GapKind gap) {
        return switch (gap) {
            case UNSHAPED_FACTORY, UNSHAPED_BUILDER, UNREADABLE_TYPE -> TYPES;
            case NO_REF -> REFS;
            case NOT_IN_PALETTE -> PALETTE;
            case UNKNOWN -> UNKNOWN;
        };
    }

    public static GlueKind fromId(String id) {
        return Arrays.stream(values()).filter(k -> k.id.equals(id)).findFirst().orElse(UNKNOWN);
    }
}
