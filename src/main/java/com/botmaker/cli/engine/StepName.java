// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Arrays;

/**
 * A step of the contract the engine writes, or a window asks about, by the name it has in Java: a type's shapes, the
 * palette's steps and the facts of a type's calls ({@link GlueStep#named()}). A step only listed is {@link #UNKNOWN}.
 */
public enum StepName {

    /** The factory a type's values are written by. */
    WRITTEN_AS("writtenAs"),
    BUILT_BY("builtBy"),
    BUILT_AS("builtAs"),

    /** A type offered in the palette. */
    OFFER("offer"),
    HIDDEN("hidden"),
    LABEL("label"),
    /** The overload that leads. */
    BY_DEFAULT("byDefault"),
    ENTRY_POINT("entryPoint"),
    FILLS("fills"),

    /** The facts of a type's calls, one {@link Point} record each. */
    EXCLUSIVE("exclusive"),
    AFTER("after"),
    IMPLIES("implies"),
    CONVERTS("converts"),
    CLEARED_ON("clearedOn"),

    UNKNOWN("");

    private final String id;

    StepName(String id) {
        this.id = id;
    }

    /** The step's method name in the contract. */
    public String id() {
        return id;
    }

    /** The step called {@code id}, or {@link #UNKNOWN}; never throws. */
    public static StepName fromId(String id) {
        return Arrays.stream(values()).filter(step -> step.id.equals(id)).findFirst().orElse(UNKNOWN);
    }
}
