// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Arrays;
import java.util.Comparator;

/**
 * How much a gap matters to a bot's author (spec {@code 2026-12-19-plugin-window-guidance-design.md} decision 2): the
 * plugin window's colours and its status filter, worst first. A choice is never a fault; a type with no gap is fine.
 */
public enum GapStatus {

    /** Breaks a bot's author: a value Studio cannot read back or edit as blocks. */
    PROBLEM("problem", "Problem"),
    /** Worth doing; nothing breaks without it. */
    SUGGESTION("suggestion", "Suggestion"),
    /** Either answer is right. */
    CHOICE("choice", "Choice"),
    /** A type with no open gap. */
    FINE("fine", "Fine"),
    UNKNOWN("unknown", "Unknown");

    private final String id;
    private final String displayName;

    GapStatus(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** Worst first, a status of an unknown gap among the gaps, before fine: how the window sorts its types. */
    public static final Comparator<GapStatus> WORST_FIRST = Comparator.comparingInt(GapStatus::rank);

    private int rank() {
        return switch (this) {
            case PROBLEM -> 0;
            case SUGGESTION -> 1;
            case CHOICE -> 2;
            case UNKNOWN -> 3;
            case FINE -> 4;
        };
    }

    /** Whether a gap of this status enters the Overview's queue of next steps. */
    public boolean queued() {
        return this == PROBLEM || this == SUGGESTION;
    }

    public static GapStatus fromId(String id) {
        return Arrays.stream(values()).filter(s -> s.id.equals(id)).findFirst().orElse(UNKNOWN);
    }
}
