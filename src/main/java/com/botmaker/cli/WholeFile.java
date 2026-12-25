// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.UUID;

/**
 * A file somebody else wrote, written again whole: the new text goes in a file beside it, which then takes its place.
 * A write that stops half way (a full disk, the process killed) leaves the old file as it was.
 */
public final class WholeFile {

    private static final int MAX_LINKS = 40;

    private WholeFile() {}

    /**
     * {@code text} as the whole of {@code file}, in UTF-8. An existing file keeps its permissions, one that is not
     * writable is refused, and a link stays a link: the file it names is the one written. The folder must exist.
     */
    public static void write(Path file, String text) throws IOException {
        Path target = target(file);
        boolean exists = Files.exists(target);
        if (exists && !Files.isWritable(target)) throw new AccessDeniedException(target.toString());
        Path part = target.resolveSibling("." + target.getFileName() + "." + UUID.randomUUID() + ".part");
        try {
            Files.createFile(part);
            if (exists) keepPermissions(target, part);
            Files.writeString(part, text, StandardOpenOption.WRITE);
            try {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** The file {@code file} names once every link is followed, which need not exist yet. */
    private static Path target(Path file) throws IOException {
        Path at = file.toAbsolutePath();
        for (int i = 0; Files.isSymbolicLink(at); i++) {
            if (i == MAX_LINKS) throw new FileSystemLoopException(file.toString());
            at = at.resolveSibling(Files.readSymbolicLink(at));
        }
        return at;
    }

    /** Before the text is written, so that a private file is never readable by others under its other name. */
    private static void keepPermissions(Path from, Path to) throws IOException {
        PosixFileAttributeView old = Files.getFileAttributeView(from, PosixFileAttributeView.class);
        if (old != null) Files.setPosixFilePermissions(to, old.readAttributes().permissions());
    }
}
