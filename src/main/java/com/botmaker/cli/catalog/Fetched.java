// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import java.util.Optional;
import java.util.function.Function;

/**
 * One file asked of GitHub. A file that is there and cannot be read is not one that is missing: taken for missing, a
 * publish would write over it. GitHub not answering is neither, and is thrown.
 */
public sealed interface Fetched<T> {

    /** GitHub has no such file. */
    record Absent<T>() implements Fetched<T> {}

    record Found<T>(T value) implements Fetched<T> {}

    /**
     * The file is there, and this version cannot read it.
     *
     * @param why a clause that starts with the file's path, with no full stop
     */
    record Unreadable<T>(String why) implements Fetched<T> {}

    /** {@code value}, or absent when there is none. */
    static <T> Fetched<T> of(Optional<T> value) {
        return value.<Fetched<T>>map(Found::new).orElseGet(Absent::new);
    }

    /** What was read; empty for an unreadable file too, so only for a caller that writes nothing over it. */
    default Optional<T> found() {
        return this instanceof Found<T>(T value) ? Optional.of(value) : Optional.empty();
    }

    /** What was read, or empty when there is no such file; {@code refusal} of the reason when it is unreadable. */
    default <X extends Exception> Optional<T> orThrow(Function<String, X> refusal) throws X {
        if (this instanceof Unreadable<T>(String why)) throw refusal.apply(why);
        return found();
    }
}
