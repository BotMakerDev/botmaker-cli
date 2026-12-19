// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.util.Arrays;

/**
 * Where an edit of a plugin's glue is (plan {@code 2026-12-19-plugin-window-guidance.md} phase 2): what the plugin
 * window says while one goes, in the order an edit meets them, {@link #READING} twice (the plugin before the edit, and
 * the view after it).
 */
public enum EditStage {

    /** Building and reading the plugin as it is, to edit it. */
    READING("reading", "Reading the plugin…"),
    /** Writing the glue's files. */
    WRITING("writing", "Writing…"),
    /** Building the plugin with the edit and checking it again. */
    BUILDING("building", "Building…"),
    UNKNOWN("unknown", "Checking…");

    private final String id;
    private final String displayName;

    EditStage(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static EditStage fromId(String id) {
        return Arrays.stream(values()).filter(s -> s.id.equals(id)).findFirst().orElse(UNKNOWN);
    }
}
