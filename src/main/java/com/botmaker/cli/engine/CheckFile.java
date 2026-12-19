// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The gaps a plugin's author dismissed: {@value #PATH} of the plugin module, one {@code <member> <reason>} per line, the
 * member as a gap prints it ({@code com.acme.Button#lines(I)Lcom/acme/Button;}, or a type's name). A blank line or one
 * starting with {@code #} is skipped. A line dismisses every gap of its member; a line naming no member of the library,
 * or giving no reason, dismisses nothing and is a finding of its own, so a dismissal cannot outlive the member it
 * excused. One whose member has no gap any more is not reported.
 *
 * @param lines the dismissals, in file order
 */
public record CheckFile(List<Line> lines) {

    /** Where the file sits, below the plugin module. */
    public static final String PATH = "src/main/botmaker/check.txt";

    public CheckFile {
        lines = List.copyOf(lines);
    }

    /**
     * One dismissal.
     *
     * @param number its line number, from 1
     * @param member the member as a gap prints it
     * @param reason why it is no gap, empty when the line gave none
     */
    public record Line(int number, String member, String reason) {
    }

    /** A line of the file that dismisses nothing, and why. */
    public record Finding(Line line, String why) {
    }

    /** The gaps left once the file is applied, and its own findings. */
    public record Result(List<Gap> gaps, List<Finding> findings) {

        public Result {
            gaps = List.copyOf(gaps);
            findings = List.copyOf(findings);
        }

        /** Whether nothing is left to settle. */
        public boolean clean() {
            return gaps.isEmpty() && findings.isEmpty();
        }
    }

    /** {@code pluginModule}'s file; no lines when it has none. */
    public static CheckFile read(Path pluginModule) throws IOException {
        Path file = pluginModule.resolve(PATH);
        if (!Files.isRegularFile(file)) {
            return new CheckFile(List.of());
        }
        return parse(Files.readAllLines(file));
    }

    /** The dismissals {@code text} holds, line by line. */
    public static CheckFile parse(List<String> text) {
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < text.size(); i++) {
            // A byte order mark an editor saved would otherwise make the first member unknown.
            String line = (i == 0 ? text.get(i).replaceFirst("^\uFEFF", "") : text.get(i)).strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int space = firstSpace(line);
            lines.add(space < 0 ? new Line(i + 1, line, "")
                    : new Line(i + 1, line.substring(0, space), line.substring(space + 1).strip()));
        }
        return new CheckFile(lines);
    }

    /** {@code model}'s gaps but those dismissed here, and the lines that dismiss nothing. */
    public Result apply(PluginModel model) {
        Set<String> known = new HashSet<>();
        for (LibraryApi.LibraryType type : model.library().types()) {
            known.add(type.name());
            type.members().forEach(m -> known.add(m.id().toString()));
        }
        Set<String> dismissed = new HashSet<>();
        List<Finding> findings = new ArrayList<>();
        for (Line line : lines) {
            if (!known.contains(line.member())) {
                findings.add(new Finding(line, "names no member of the library: it is gone, or misspelled"));
            } else if (line.reason().isEmpty()) {
                findings.add(new Finding(line, "gives no reason"));
            } else {
                dismissed.add(line.member());
            }
        }
        List<Gap> gaps = model.gaps().stream().filter(g -> !dismissed.contains(g.member().toString())).toList();
        return new Result(gaps, findings);
    }

    private static int firstSpace(String line) {
        for (int i = 0; i < line.length(); i++) {
            if (Character.isWhitespace(line.charAt(i))) {
                return i;
            }
        }
        return -1;
    }
}
