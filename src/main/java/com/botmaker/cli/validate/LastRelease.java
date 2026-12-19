// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import java.nio.file.Path;

/**
 * The plugin's release before the one checked, as {@code com.botmaker.cli} resolved it (2026-12-16): what
 * {@link Check#REMOVALS} compares the build with. Resolved outside this package for the reason {@link PluginSubject}
 * gives.
 *
 * @param version its version, as its tag names it; {@code null} for none
 * @param classes its jar (or a classes directory); {@code null} for none
 * @param sources its sources, a {@code -sources.jar} or a directory; {@code null} when it published none
 * @param missing why it could not be had; {@code null} when it was, or when there is none
 * @param library the library it pinned beside the one the build pins now, which {@link Check#LIBRARY_REMOVALS}
 *                compares (2026-12-19); {@code null} when the plugin names no library by the naming standard
 */
public record LastRelease(String version, Path classes, Path sources, String missing, Library library) {

    /**
     * The plugin's library, {@code <name>} beside its {@code <name>-plugin} (2026-12-19), at two pins.
     *
     * @param name    its {@code groupId:artifactId}
     * @param then    the jar the last release pinned; {@code null} when it pinned none or could not be had
     * @param now     the jar or classes directory the build pins; {@code null} when the classpath has none
     * @param missing why {@code then} or {@code now} could not be had, or why the last release pinned none; {@code null}
     *                when both were had
     */
    public record Library(String name, Path then, Path now, String missing) {

        public static Library of(String name, Path then, Path now) {
            return new Library(name, then, now, null);
        }

        /** One of the two could not be had, or the last release pinned none: {@code why} says which. */
        public static Library unknown(String name, String why) {
            return new Library(name, null, null, why);
        }
    }

    /** A first release: nothing came before it. */
    public static LastRelease none() {
        return new LastRelease(null, null, null, null, null);
    }

    /** One that exists but could not be had, or that nothing looked for: the check is a skip saying {@code why}. */
    public static LastRelease unknown(String why) {
        return new LastRelease(null, null, null, why, null);
    }

    public static LastRelease of(String version, Path classes, Path sources) {
        return new LastRelease(version, classes, sources, null, null);
    }

    /** The same release, with the library it pinned. */
    public LastRelease pinning(Library pinned) {
        return new LastRelease(version, classes, sources, missing, pinned);
    }

    /** Whether no release came before the one checked. */
    public boolean first() {
        return classes == null && missing == null;
    }
}
