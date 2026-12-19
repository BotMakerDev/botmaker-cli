// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.engine.CheckFile;
import com.botmaker.cli.engine.Gap;
import com.botmaker.cli.engine.GapKind;
import com.botmaker.cli.engine.PluginModel;
import com.botmaker.cli.project.PluginModules;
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
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * {@code botmaker plugin check} (2026-12-19, plan {@code 2026-12-19-plugin-engine.md} phase 6) — what the plugin's glue
 * leaves out of its library, as the engine's gaps grouped by kind, less those {@link CheckFile} dismisses. A front end:
 * the model is {@link Subjects#model}'s and the rules {@link PluginModel}'s.
 */
@Command(name = "check",
        header = "List what the plugin's glue leaves out of its library.",
        description = "Builds the plugin, then lists each gap between the library and its plugin: a factory with no"
                + " shape, a chain step or type a bot builds that Studio cannot read back, an overload with no"
                + " reference, a type the palette neither offers nor hides. Dismiss one in"
                + " src/main/botmaker/check.txt, `<member> <reason>` per line. Exit 1 while a gap or a stale"
                + " dismissal is left.",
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
        PluginModel model = parent.main().subjects().model(dir);
        CheckFile.Result result = CheckFile.read(PluginModules.local(dir)).apply(model);
        if (json) {
            console.out(json(result));
        } else {
            text(result).forEach(console::out);
        }
        return result.clean() ? 0 : 1;
    }

    /** The report's lines: each kind's gaps under its name, then the stale dismissals, then the count. */
    static List<String> text(CheckFile.Result result) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<GapKind, List<Gap>> kind : byKind(result.gaps()).entrySet()) {
            lines.add(kind.getKey().displayName() + " (" + kind.getValue().size() + ")");
            kind.getValue().forEach(g -> lines.add("  " + g.member() + " — " + g.why()));
            lines.add("");
        }
        if (!result.findings().isEmpty()) {
            lines.add(CheckFile.PATH + " (" + result.findings().size() + ")");
            result.findings().forEach(f -> lines.add("  line " + f.line().number() + ": " + f.line().member() + " — "
                    + f.why()));
            lines.add("");
        }
        if (result.clean()) {
            lines.add("No gap.");
        } else {
            lines.add(result.gaps().size() + " gap(s), " + result.findings().size() + " stale dismissal(s). Dismiss"
                    + " a gap in " + CheckFile.PATH + ": `<member> <reason>`.");
        }
        return lines;
    }

    /** {@code {"gaps":[{kind, member, why}], "stale":[{line, member, why}]}}, the gaps in the model's order. */
    static String json(CheckFile.Result result) throws JsonProcessingException {
        ObjectNode root = JSON.createObjectNode();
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

    private static Map<GapKind, List<Gap>> byKind(List<Gap> gaps) {
        Map<GapKind, List<Gap>> kinds = new EnumMap<>(GapKind.class);
        gaps.forEach(g -> kinds.computeIfAbsent(g.kind(), k -> new ArrayList<>()).add(g));
        return kinds;
    }
}
