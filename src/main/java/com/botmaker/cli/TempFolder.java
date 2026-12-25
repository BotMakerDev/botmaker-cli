// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** A folder of the temporary directory, deleted with everything in it when closed. */
public record TempFolder(Path path) implements AutoCloseable {

    public static TempFolder create(String prefix) throws IOException {
        return new TempFolder(Files.createTempDirectory(prefix));
    }

    /** Never throws: a file that cannot be deleted is left to the system's own cleaning, and says nothing of the work. */
    @Override
    public void close() {
        List<Path> all;
        try (Stream<Path> walk = Files.walk(path)) {
            all = walk.sorted(Comparator.reverseOrder()).toList();
        } catch (IOException | UncheckedIOException unreadable) {
            return;
        }
        // Links are deleted, not followed. File.delete reports by its answer, so one failure stops nothing.
        for (Path each : all) each.toFile().delete();
    }
}
