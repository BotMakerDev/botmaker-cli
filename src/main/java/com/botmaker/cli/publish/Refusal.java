// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.publish;

/** Why a publish stopped, worded for the author: the next step it did not take, and what to do instead. */
public final class Refusal extends Exception {

    /** What a caller words, or acts on, in its own way: never told by the message. */
    public enum Why {
        /** The version's tag is on another commit than HEAD, and nothing is published at it. */
        TAG_ELSEWHERE,
        /** Anything else: the message is all there is to say. */
        OTHER
    }

    private final Why why;

    public Refusal(String message) {
        this(Why.OTHER, message);
    }

    public Refusal(Why why, String message) {
        super(message);
        this.why = why;
    }

    public Why why() {
        return why;
    }
}
