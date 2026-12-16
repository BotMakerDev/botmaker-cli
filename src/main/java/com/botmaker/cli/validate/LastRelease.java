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
 */
public record LastRelease(String version, Path classes, Path sources, String missing) {

    /** A first release: nothing came before it. */
    public static LastRelease none() {
        return new LastRelease(null, null, null, null);
    }

    /** One that exists but could not be had, or that nothing looked for: the check is a skip saying {@code why}. */
    public static LastRelease unknown(String why) {
        return new LastRelease(null, null, null, why);
    }

    public static LastRelease of(String version, Path classes, Path sources) {
        return new LastRelease(version, classes, sources, null);
    }

    /** Whether no release came before the one checked. */
    public boolean first() {
        return classes == null && missing == null;
    }
}
