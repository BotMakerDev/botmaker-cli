// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.Gap;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Parameters;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;

/**
 * {@code botmaker plugin check} (2026-12-19, plan {@code 2026-12-19-plugin-engine.md} phase 6) — what the plugin's glue
 * leaves out of its library, as the engine's gaps grouped by kind, less those {@link CheckFile} dismisses. A front end
 * of {@link PluginEngine}, over {@link Subjects#model}.
 */
@Command(name = "check",
        header = "List what the plugin's glue leaves out of its library.",
        description = "Builds the plugin, then lists each gap between the library and its plugin: a factory with no"
                + " shape, a chain step or type a bot builds that Studio cannot read back, an overload with no"
                + " reference, a type the palette neither offers nor hides. Dismiss one in"
                + " src/main/botmaker/check.txt, `<member> <reason>` per line. Exit 1 while a gap or a stale"
                + " dismissal is left, or when the plugin's library is not among its dependencies. A plugin meant to"
                + " have no library says <botmaker.library>none</botmaker.library> in its pom.",
        mixinStandardHelpOptions = true)
final class PluginCheckCommand implements Callable<Integer> {

    private static final ObjectMapper JSON = new ObjectMapper();

    @ParentCommand
    private PluginCommand parent;

    @Parameters(index = "0", arity = "0..1", paramLabel = "<dir>",
            description = "The plugin project, or the repository holding it. Default: the working directory")
    private String dirArgument;

    @Option(names = "--json", description = "Print the gaps and the stale dismissals as JSON, for an agent.")
    private boolean json;

    @Override
    public Integer call() throws IOException {
        Console console = parent.main().console();
        Path dir = Path.of(dirArgument != null ? dirArgument : ".").toAbsolutePath().normalize();
        PluginEngine.Checked checked = new PluginEngine(parent.main().subjects()::model).checked(dir);
        if (json) {
            console.out(json(checked.result(), checked.noLibrary()));
        } else {
            checked.answer().lines().forEach(console::out);
        }
        return checked.answer().clean() ? 0 : 1;
    }

    /**
     * {@code {"gaps":[{kind, member, why}], "stale":[{line, member, why}]}}, the gaps in the model's order, and
     * {@code "noLibrary"}, why nothing was compared, when nothing was.
     */
    static String json(CheckFile.Result result, String noLibrary) throws JsonProcessingException {
        ObjectNode root = JSON.createObjectNode();
        if (!noLibrary.isEmpty()) root.put("noLibrary", noLibrary);
        ArrayNode gaps = root.putArray("gaps");
        for (Gap gap : result.gaps()) {
            gaps.addObject().put("kind", gap.kind().id()).put("member", gap.member().toString()).put("why", gap.why());
        }
        ArrayNode stale = root.putArray("stale");
        for (CheckFile.Finding finding : result.findings()) {
            stale.addObject().put("line", finding.line().number()).put("member", finding.line().member())
                    .put("why", finding.why());
        }
        return JSON.writeValueAsString(root);
    }
}
