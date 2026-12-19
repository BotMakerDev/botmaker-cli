// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Objects;

/**
 * One thing a plugin's glue does not say about its library.
 *
 * @param kind   what is missing
 * @param member the library member or type it is about
 * @param why    one line for the person reading it
 */
public record Gap(GapKind kind, Member member, String why) {

    public Gap {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(member, "member");
        Objects.requireNonNull(why, "why");
    }
}
