// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TempFolderTest {

    @Test
    void closingDeletesWhatIsInItAndNotWhatALinkPointsTo(@TempDir Path elsewhere) throws IOException {
        Path kept = Files.writeString(elsewhere.resolve("kept"), "kept");
        Path made;
        try (TempFolder folder = TempFolder.create("botmaker-test")) {
            made = folder.path();
            Files.writeString(Files.createDirectories(made.resolve("a/b")).resolve("file"), "x");
            Files.createSymbolicLink(made.resolve("link"), elsewhere);
        }
        assertFalse(Files.exists(made));
        assertTrue(Files.exists(kept));
    }

    @Test
    void closingAFolderThatIsGoneSaysNothing() throws IOException {
        TempFolder folder = TempFolder.create("botmaker-test");
        folder.close();
        folder.close();
        assertFalse(Files.exists(folder.path()));
    }
}
