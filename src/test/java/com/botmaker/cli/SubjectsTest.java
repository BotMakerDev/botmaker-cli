// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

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
    void a_tag_whose_number_is_too_long_is_no_release() {
        assertEquals("v1.2.0", Subjects.previous(List.of("v1.2.0", "v1.99999999999.0"), "main-SNAPSHOT"));
    }

    @Test
    void a_first_release_has_none() {
        assertNull(Subjects.previous(TAGS, "1.0.0-SNAPSHOT"));
        assertNull(Subjects.previous(List.of(), "1.0.0"));
    }

    @Test
    void a_coordinate_names_the_repository_jitpack_builds_it_from() {
        assertEquals(Optional.of("https://github.com/BotMakerDev/botmaker-plugin-basics.git"),
                Subjects.repositoryUrl("com.github.BotMakerDev", "botmaker-plugin-basics"));
        assertEquals(Optional.of("https://github.com/BotMakerDev/botmaker-sdk.git"),
                Subjects.repositoryUrl("com.github.BotMakerDev.botmaker-sdk", "sdk-plugin"));
        assertEquals(Optional.empty(), Subjects.repositoryUrl("org.example", "thing"));
        assertEquals(Optional.empty(), Subjects.repositoryUrl("com.github.", "thing"));
    }
}
