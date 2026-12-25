// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import java.util.function.Supplier;

/**
 * Plugin code called once: what it answered, or what it threw. The checks' one rule for what they catch: an
 * exception, a class that does not link, and an {@code assert} of the plugin's own.
 *
 * @param answer what it answered; null when it threw, or when that is its answer
 * @param threw  what it threw, or null
 */
record Asked<T>(T answer, Throwable threw) {

    static <T> Asked<T> of(Supplier<? extends T> question) {
        try {
            return new Asked<>(question.get(), null);
        } catch (RuntimeException | LinkageError | AssertionError e) {
            return new Asked<>(null, e);
        }
    }

    boolean failed() {
        return threw != null;
    }

    /**
     * Whether it failed only because this classpath has no JavaFX ({@code javafx} false): a limit of the place the
     * check runs in, never the plugin's fault. The contract builds a holder itself and wraps a {@code LinkageError}
     * in its own exception ("… could not be loaded"), so the whole cause chain is read.
     */
    boolean lacksJavaFx(boolean javafx) {
        return failed() && !javafx && linksJavaFx(threw);
    }

    /**
     * Whether {@code failure}, or what caused it, is a JavaFX class not found: the first link names it
     * ({@code javafx/scene/Node}), and a class whose initialiser failed on it is "Could not initialize class …"
     * afterwards, with the first failure as its cause.
     */
    static boolean linksJavaFx(Throwable failure) {
        for (Throwable each = failure; each != null; each = each.getCause()) {
            if (String.valueOf(each.getMessage()).contains("javafx/")) return true;
            if (each.getCause() == each) break;
        }
        return false;
    }
}
