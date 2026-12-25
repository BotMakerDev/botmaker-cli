// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.publish;

import java.util.Optional;

/**
 * The kind's own checks a publish runs: the folder's before anything is tagged, and a plugin's published jar once
 * JitPack built it (the subject the catalog's check builds). An interface because each needs Maven and the cli's
 * {@code Subjects}, which a test answers in place of.
 */
public interface Checks {

    /**
     * What a check found. A plugin's entry is named by its repository, so nothing read off the jar names it
     * (2026-10-27, with the plugin id).
     *
     * @param refusal why it failed, or empty when it passed
     */
    record Result(Optional<String> refusal) {

        public static Result passed() {
            return new Result(Optional.empty());
        }

        public static Result refused(String why) {
            return new Result(Optional.of(why));
        }
    }

    /**
     * The folder at {@code HEAD}: a plugin's {@code PluginValidator} checks, a bot's rules 6–8 (a catalog plugin at a
     * released version, it compiles, a class holds {@code main}).
     */
    Result folder(PublishTarget target, Listener listener);

    /** A plugin's {@code PluginValidator} checks on {@code coordinate} ({@code group:artifact:tag}) as Maven resolves it. */
    Result published(String coordinate, Listener listener);
}
