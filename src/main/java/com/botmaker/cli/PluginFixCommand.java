// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GlueEdits;
import com.botmaker.cli.engine.PluginModel;
import com.botmaker.cli.engine.Point;
import com.botmaker.cli.project.PluginModules;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Parameters;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * {@code botmaker plugin fix} (2026-12-19, plan {@code 2026-12-19-plugin-engine.md} phase 7) — writes the fix of each
 * gap {@code plugin check} lists, or of those named, and each {@code --point} as its schema step, through
 * {@link GlueEdits}. The plugin is built again after: a fix that does not compile is put back, and what is left is
 * reported as {@code check} reports it.
 */
@Command(name = "fix",
        header = "Write the glue that clears the plugin's gaps, and the facts you point out.",
        description = "Builds the plugin, writes the fix of each gap `plugin check` lists (or of each --gap): a part"
                + " for a factory, a Ref constant in LibraryRefs for a member named nowhere, an offer in the palette."
                + " --point <kind> <type> <call>… writes a fact about a type's calls as its CallSchema step; kinds "
                + Point.KINDS + ". Builds again and puts every file back if it no longer compiles. Exit 1 while a gap"
                + " is left.",
        mixinStandardHelpOptions = true)
final class PluginFixCommand implements Callable<Integer> {

    @ParentCommand
    private PluginCommand parent;

    @Parameters(index = "0", arity = "0..1", paramLabel = "<dir>",
            description = "The plugin project, or the repository holding it. Default: the working directory")
    private String dirArgument;

    @Option(names = "--gap", paramLabel = "<member>",
            description = "Fix only this gap, its member as `plugin check` prints it. Repeatable; default: every gap.")
    private List<String> gaps = new ArrayList<>();

    @Option(names = "--point", arity = "3..*", paramLabel = "<word>",
            description = "A fact: <kind> <type> <call>…, a call as Type::name or as `plugin check` prints it. One"
                    + " per run, last on the line: its words run to the end, so <dir> goes before it.")
    private List<String> point = new ArrayList<>();

    @Override
    public Integer call() throws IOException {
        Console console = parent.main().console();
        Path dir = Path.of(dirArgument != null ? dirArgument : ".").toAbsolutePath().normalize();
        PluginModel model = parent.main().subjects().model(dir);
        Path module = PluginModules.local(dir);
        List<Gap> open = CheckFile.read(module).apply(model).gaps();
        List<Gap> chosen = new ArrayList<>();
        for (String wanted : gaps) {
            // A type has up to two gaps of its own (unreadable, not in the palette): both are its.
            List<Gap> matching = open.stream().filter(g -> g.member().toString().equals(wanted)).toList();
            if (matching.isEmpty()) {
                console.error("No gap of " + wanted + ": run `botmaker plugin check` for the list.");
                return 1;
            }
            chosen.addAll(matching);
        }
        if (gaps.isEmpty() && point.isEmpty()) {
            chosen.addAll(open);
        }
        Point pointed;
        try {
            pointed = point.isEmpty() ? null : Point.parse(point, model.library());
        } catch (IllegalArgumentException e) {
            console.error(e.getMessage());
            return 1;
        }

        GlueEdits edits = GlueEdits.open(model);
        for (Gap gap : chosen) {
            try {
                edits.fix(gap).forEach(line -> console.out("Wrote " + line));
            } catch (IllegalStateException e) {
                console.out("Left " + gap.member() + ": " + e.getMessage());
            }
        }
        if (pointed != null) {
            console.out(edits.point(pointed).map(line -> "Wrote " + line)
                    .orElse("The schema of " + pointed.owner() + " states it already."));
        }
        List<GlueEdits.Written> written = edits.write();
        if (written.isEmpty()) {
            console.out("Nothing to change.");
            return open.isEmpty() ? 0 : 1;
        }
        CheckFile.Result after;
        try {
            after = CheckFile.read(module).apply(parent.main().subjects().model(dir));
        } catch (IOException e) {
            GlueEdits.restore(written);
            console.error("Put every file back: " + e.getMessage());
            return 1;
        }
        PluginCheckCommand.text(after).forEach(console::out);
        return after.clean() ? 0 : 1;
    }
}
