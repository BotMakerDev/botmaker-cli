// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.Mvn;
import com.botmaker.cli.TempFolder;
import com.botmaker.cli.validate.Check;
import com.botmaker.cli.validate.CheckResult;
import com.botmaker.cli.validate.PluginSubject;
import com.botmaker.cli.validate.PluginValidator;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * {@link PluginValidator} in a Java process of its own, for the catalog's check: the validator constructs the plugin,
 * and what the plugin does to its process (ends it, never returns, prints) must not decide the check.
 *
 * <p>The subject goes in by standard input with an id made for this run; the report comes back as one line of standard
 * output that starts with the id, anything else printed being the plugin's. Only a whole report counts, one result for
 * every {@link Check}: how the process ended says nothing by itself.
 */
final class ValidatorProcess {

    /** Far over what the checks take: a plugin that is still running then never ends. */
    static final Duration LIMIT = Duration.ofMinutes(10);

    private static final ObjectMapper JSON = new ObjectMapper();

    private record Asked(String id, PluginSubject subject) {}

    /** The checks gave no whole report; the message says why, for the author. */
    static final class NoReport extends Exception {
        NoReport(String message) {
            super(message);
        }
    }

    private ValidatorProcess() {}

    /** What {@link PluginValidator#validate} answers for {@code subject}, asked in a new process for at most {@code limit}. */
    static List<CheckResult> validate(PluginSubject subject, Duration limit) throws IOException, NoReport {
        String id = UUID.randomUUID().toString();
        try (TempFolder work = TempFolder.create("botmaker-checks")) {
            // A file, not a pipe: a plugin that prints without end cannot block this side.
            Path output = work.path().resolve("output");
            Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-cp", System.getProperty("java.class.path"), ValidatorProcess.class.getName())
                    .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                // The subject is read whole before the plugin loads, so this ends too.
                try (OutputStream in = process.getOutputStream()) {
                    JSON.writeValue(in, new Asked(id, subject));
                }
                if (!process.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS)) {
                    throw new NoReport("the plugin's checks were still running after " + limit.toSeconds()
                            + " seconds");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while the plugin's checks ran", e);
            } finally {
                Mvn.kill(process);
            }
            return report(id, output, process.exitValue());
        }
    }

    private static List<CheckResult> report(String id, Path output, int exit) throws IOException, NoReport {
        List<String> reports;
        // Latin-1 reads any byte: the plugin's own output need not be text. The report's line is ASCII.
        try (var lines = Files.lines(output, StandardCharsets.ISO_8859_1)) {
            reports = lines.filter(line -> line.startsWith(id)).toList();
        }
        if (reports.size() != 1) {
            throw new NoReport("the process ended (exit " + exit + ") before the plugin's checks did: the plugin"
                    + " ended it, which it must not, or the process could not start or ran out of memory");
        }
        List<CheckResult> results = JSON.readValue(reports.getFirst().substring(id.length()), new TypeReference<>() {});
        Set<Check> answered = results.stream().map(CheckResult::check)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Check.class)));
        if (results.size() != Check.values().length || answered.size() != results.size()) {
            throw new NoReport("the plugin's checks gave " + results.size() + " results of " + Check.values().length);
        }
        return results;
    }

    /** The other side: reads the subject, checks it and writes the report. */
    public static void main(String[] args) throws IOException {
        Asked asked = JSON.readValue(System.in, Asked.class);
        PrintStream out = System.out;
        System.setOut(new PrintStream(OutputStream.nullOutputStream()));
        List<CheckResult> results = PluginValidator.validate(asked.subject());
        out.println();
        out.println(asked.id() + ascii(JSON.writeValueAsString(results)));
        out.flush();
        // Halted: a thread or a shutdown hook the plugin left would keep the process.
        Runtime.getRuntime().halt(0);
    }

    /** JSON with every character past ASCII escaped, so the console's encoding changes nothing. */
    private static String ascii(String json) {
        StringBuilder out = new StringBuilder(json.length());
        json.chars().forEach(c -> {
            if (c < 0x80) out.append((char) c);
            else out.append(String.format("\\u%04x", c));
        });
        return out.toString();
    }
}
