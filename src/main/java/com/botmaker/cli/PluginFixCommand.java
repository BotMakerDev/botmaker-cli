// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.engine.GlueEdits;
import com.botmaker.cli.engine.Point;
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
 * reported as {@code check} reports it. A front end of {@link PluginEngine#fix}.
 */
@Command(name = "fix",
        header = "Write the glue that clears the plugin's gaps, and the facts you point out.",
        description = "Builds the plugin, writes the fix of each gap `plugin check` lists (or of each --gap): a part"
                + " for a factory, a Ref constant in LibraryRefs for a member named nowhere, an offer in the palette."
                + " --point <kind> <type> <call>… writes a fact about a type's calls as its CallSchema step; kinds "
                + Point.KINDS + ". --edit <kind> <words>… writes what is no gap's fix, its kinds listed under"
                + " --edit. Builds again and puts every file back if it no longer compiles. Exit 1 while a gap is left.",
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

    @Option(names = "--edit", arity = "2..*", paramLabel = "<word>",
            description = "An edit that is no gap's fix: <kind> <words>…, alone on the run and last on the line:"
                    + " hide <member> [why…]; show <member>; label <member> <label…>; lead <member>; entry-point"
                    + " <member> on|off; fills <factory> [label…]; offer <type> <category>; drop <type>; add-shape"
                    + " <factory>; remove-shape <factory>; remove-fact <point kind> <type> <call>…; dismiss"
                    + " <member|type> <reason…>; undismiss <member|type>.")
    private List<String> edit = new ArrayList<>();

    @Override
    public Integer call() throws IOException {
        Console console = parent.main().console();
        Path dir = Path.of(dirArgument != null ? dirArgument : ".").toAbsolutePath().normalize();
        PluginEngine.Answer answer;
        try {
            if (!edit.isEmpty() && (!gaps.isEmpty() || !point.isEmpty())) {
                throw new IllegalArgumentException("--edit goes alone: no --gap or --point beside it");
            }
            PluginEngine engine = new PluginEngine(parent.main().subjects()::model);
            answer = edit.isEmpty() ? engine.fix(dir, gaps, point) : engine.editWords(dir, edit);
        } catch (IllegalArgumentException e) {
            console.error(e.getMessage());
            return 1;
        }
        answer.lines().forEach(console::out);
        return answer.clean() ? 0 : 1;
    }
}
