// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SubjectsTest {

    private static final List<String> TAGS = List.of("v1.2.0", "v1.10.0", "v1.9.3", "nightly", "v1.11.0-SNAPSHOT");

    @Test
    void the_last_release_is_the_newest_tag_older_than_the_version_checked() {
        assertEquals("v1.10.0", Subjects.previous(TAGS, "1.11.0-SNAPSHOT"));
        assertEquals("v1.9.3", Subjects.previous(TAGS, "v1.10.0"));
        assertEquals("v1.10.0", Subjects.previous(TAGS, "main-SNAPSHOT"), "no version: the newest of all");
    }

    @Test
    void a_first_release_has_none() {
        assertNull(Subjects.previous(TAGS, "1.0.0-SNAPSHOT"));
        assertNull(Subjects.previous(List.of(), "1.0.0"));
    }
}
