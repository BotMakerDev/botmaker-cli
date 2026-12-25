// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class WholeFileTest {

    @TempDir
    Path dir;

    @Test
    void aNewFileAndAnOldOneHoldTheTextAndNothingIsLeftBeside() throws IOException {
        Path file = dir.resolve("config.toml");
        WholeFile.write(file, "é = 1\n");
        assertEquals("é = 1\n", Files.readString(file));
        WholeFile.write(file, "b");
        assertEquals("b", Files.readString(file));
        assertEquals(1, beside(), "no .part file stays");
    }

    @Test
    void anOldFileKeepsItsPermissionsAndALinkStaysALink() throws IOException {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Path real = Files.writeString(Files.createDirectory(dir.resolve("dotfiles")).resolve("mine.json"), "old");
        Set<PosixFilePermission> mine = PosixFilePermissions.fromString("rw-------");
        Files.setPosixFilePermissions(real, mine);
        Path link = Files.createSymbolicLink(dir.resolve("mine.json"), Path.of("dotfiles", "mine.json"));

        WholeFile.write(link, "new");
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("new", Files.readString(real));
        assertEquals(mine, Files.getPosixFilePermissions(real));
    }

    @Test
    void aWriteThatFailsLeavesTheOldFile() throws IOException {
        Path folder = Files.createDirectory(dir.resolve("taken"));
        Files.writeString(folder.resolve("inside"), "kept");
        assertThrows(IOException.class, () -> WholeFile.write(folder, "text"));
        assertEquals("kept", Files.readString(folder.resolve("inside")));
        assertEquals(1, beside(), "no .part file stays");
    }

    private long beside() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.count();
        }
    }
}
