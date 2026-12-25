// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.validate.Check;
import com.botmaker.cli.validate.CheckResult;
import com.botmaker.cli.validate.LastRelease;
import com.botmaker.cli.validate.PluginSubject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginChecksTest {

    private static final String PATH = "plugins/somedev__thing.json";

    @Test
    void what_jitpack_does_not_serve_is_refused_before_anything_downloads() throws IOException {
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "", null);
        List<Finding> findings = PluginChecks.check(THING, THING.newest(), PATH, facts, null);
        assertTrue(findings.getFirst().message().contains("JitPack does not serve com.github.somedev:thing:v1"),
                findings.toString());
    }

    @Test
    void a_jar_or_pom_that_changed_after_it_was_pinned_is_refused_before_anything_runs() throws IOException {
        FakeFacts facts = new FakeFacts().repo("somedev/thing", 2, "", null);
        facts.jitpack.add("com.github.somedev:thing:v1");
        assertEquals(List.of(), PluginChecks.pinFindings(PATH, "com.github.somedev:thing", THING.newest(), facts));

        facts.hashes.put("com.github.somedev:thing:jar:v1", FakeFacts.shaOf("rebuilt"));
        List<Finding> findings = PluginChecks.check(THING, THING.newest(), PATH, facts, null);
        assertTrue(Finding.refused(findings));
        assertTrue(findings.getFirst().message().contains("the jar JitPack serves for com.github.somedev:thing:v1"
                + " hashes to " + FakeFacts.shaOf("rebuilt")), findings.toString());
    }

    @Test
    void the_jar_maven_resolved_is_the_pinned_one(@TempDir Path m2) throws IOException {
        Path jar = Files.writeString(m2.resolve("thing-v1.jar"), "the jar");
        Files.writeString(m2.resolve("thing-v1.pom"), "the pom");
        ApprovedRelease pinned = new ApprovedRelease("v1", FakeFacts.commitOf("v1"), FakeFacts.shaOf("the jar"),
                FakeFacts.shaOf("the pom"));
        assertEquals(List.of(), PluginChecks.resolvedFindings(PATH, "com.github.somedev:thing", pinned, List.of(jar)));

        Files.writeString(jar, "another jar");
        List<Finding> findings = PluginChecks.resolvedFindings(PATH, "com.github.somedev:thing", pinned, List.of(jar));
        assertTrue(findings.getFirst().message().contains("the jar Maven resolved"), findings.toString());
        assertTrue(Finding.refused(PluginChecks.resolvedFindings(PATH, "com.github.somedev:thing", pinned, List.of())));
    }

    /** A check nobody could ask refuses nothing, and the pull request says it was not asked. */
    @Test
    void a_skipped_check_is_a_warning_and_a_last_release_not_fetched_asks_for_a_re_run() {
        PluginSubject subject = PluginSubject.local(List.of(), null);
        List<CheckResult> results = List.of(CheckResult.pass(Check.LOADS, "1 plugin"),
                CheckResult.skip(Check.EDITORS, "no JavaFX"), CheckResult.skip(Check.REMOVALS, "could not fetch v0"));

        List<Finding> unfetched = PluginChecks.skipped(PATH, subject.after(LastRelease.unknown("could not fetch v0")),
                results);
        assertFalse(Finding.refused(unfetched));
        assertEquals(List.of("the check editors did not run: no JavaFX",
                "the check removals did not run: could not fetch v0. Re-run the check."),
                unfetched.stream().map(Finding::message).toList());

        List<Finding> unread = PluginChecks.skipped(PATH, subject.after(LastRelease.none()), results);
        assertEquals("the check removals did not run: could not fetch v0", unread.getLast().message());
    }

    private static final PluginEntry THING = new PluginEntry("somedev/thing",
            List.of(FakeFacts.pluginRelease("v1")));
}
