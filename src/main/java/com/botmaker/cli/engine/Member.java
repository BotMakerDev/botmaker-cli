// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Objects;

/**
 * A member or type of a library as the engine knows it, never loaded: the catalog's {@code MemberId} holds a
 * {@code Class}, and the engine reads class files and sources only.
 *
 * @param owner      the binary name of its declaring type ({@code com.acme.Button$Kind})
 * @param name       a method's name, {@code <init>} for a constructor, empty for a type
 * @param descriptor the JVM descriptor ({@code (Ljava/lang/String;)Lcom/acme/Button;}), empty for a type
 */
public record Member(String owner, String name, String descriptor) {

    public Member {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
    }

    /** The type itself, for a gap about a whole type. */
    public static Member type(String owner) {
        return new Member(owner, "", "");
    }

    public boolean isType() {
        return name.isEmpty();
    }

    /** The parameters' part of the descriptor, {@code (I)}: two references to one method may differ in return. */
    public String parameters() {
        int close = descriptor.indexOf(')');
        return close < 0 ? descriptor : descriptor.substring(0, close + 1);
    }

    /** {@code com.acme.Button#lines(I)Lcom/acme/Button;}, or the owner alone for a type. */
    @Override
    public String toString() {
        return isType() ? owner : owner + "#" + name + descriptor;
    }
}
