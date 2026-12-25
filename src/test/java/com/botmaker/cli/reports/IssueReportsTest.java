// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.reports;

import com.botmaker.runlog.IssueText;
import com.botmaker.runlog.Problem;
import com.botmaker.runlog.ReportTarget;
import com.botmaker.runlog.RunFacts;
import com.botmaker.runlog.Scrubber;
import com.botmaker.runlog.api.Level;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bot's issues read once, cached, refreshed by what changed, rebuilt when the cache is gone. */
class IssueReportsTest {

    @TempDir
    Path cache;

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ReportTarget BOT = new ReportTarget("author", "bot");
    private static final Scrubber SCRUB = Scrubber.of(null, null, List.of());
    private static final Problem PROBLEM = new Problem("com.example.Collect:3|x.Screens.goTo|warn", Level.WARN,
            "com.example.Collect", 3, "x.Screens", "goTo", "Home", "stuck", 2, 0, 0, List.of(), 0);

    private static RunFacts facts(String tag) {
        return new RunFacts("com.example:bot", tag, "abc", false, Map.of(), "Linux", 0, Map.of("Flow", "Daily"));
    }

    /** GitHub as a map of paths; any other path is an empty list, {@code down} fails every call. */
    private static final class FakeGitHub implements GitHubGet {
        final Map<String, String> answers = new HashMap<>();
        final List<String> asked = new ArrayList<>();
        boolean down;

        @Override
        public String get(String path) throws IOException {
            asked.add(path);
            if (down) throw new IOException("GitHub could not be reached");
            return answers.entrySet().stream().filter(e -> path.startsWith(e.getKey())).map(Map.Entry::getValue)
                    .findFirst().orElse("[]");
        }
    }

    private static String issues() {
        ArrayNode list = JSON.createArrayNode();
        list.addObject().put("number", 1).put("state", "open").put("title", IssueText.title(PROBLEM, SCRUB))
                .put("body", IssueText.body(PROBLEM, facts("v1"), SCRUB)).put("comments", 1)
                .put("created_at", "2026-11-01T10:00:00Z").put("updated_at", "2026-11-02T10:00:00Z");
        list.addObject().put("number", 2).put("state", "open").put("title", "Feature request")
                .put("body", "Please add a flow.").put("comments", 0)
                .put("created_at", "2026-11-01T11:00:00Z").put("updated_at", "2026-11-01T11:00:00Z");
        list.addObject().put("number", 3).put("state", "open").put("title", "A pull request").put("body", "")
                .put("created_at", "2026-11-01T12:00:00Z").put("updated_at", "2026-11-03T12:00:00Z")
                .putObject("pull_request");
        return list.toString();
    }

    private static String comments() {
        ArrayNode list = JSON.createArrayNode();
        list.addObject().put("body", IssueText.comment(PROBLEM, facts("v2"), SCRUB))
                .put("created_at", "2026-11-02T10:00:00Z");
        list.addObject().put("body", "Same here!").put("created_at", "2026-11-02T11:00:00Z");
        return list.toString();
    }

    private static FakeGitHub github() {
        FakeGitHub github = new FakeGitHub();
        github.answers.put("repos/author/bot/issues?", issues());
        github.answers.put("repos/author/bot/issues/1/comments", comments());
        return github;
    }

    @Test
    void readsReportIssuesAndTheirCommentsCachesThemAndRefreshesWhatChanged() {
        FakeGitHub github = github();
        Reports first = new IssueReports(github, cache).read(BOT);
        assertEquals(2, first.report().occurrences().size(), "the issue and its BotMaker comment, nothing else");
        assertEquals(4, first.report().occurrences().stream().mapToInt(o -> o.count()).sum());
        assertEquals(List.of(new Reports.Issue(1, true, IssueText.title(PROBLEM, SCRUB))),
                first.issues().get(PROBLEM.fingerprint()));
        assertEquals(List.of(), first.notes());
        assertTrue(github.asked.stream().noneMatch(p -> p.contains("/issues/2/")), "no comments of a non-report");

        github.asked.clear();
        github.answers.put("repos/author/bot/issues?", "[]");
        Reports again = new IssueReports(github, cache).read(BOT);
        assertTrue(github.asked.getFirst().contains("&since=2026-11-02T10%3A00%3A00Z"), github.asked.getFirst());
        assertEquals(first.report().occurrences(), again.report().occurrences(), "the cache answers");
    }

    @Test
    void aDeletedCacheIsRebuiltAndAnUnreachableGitHubLeavesTheCache() throws IOException {
        FakeGitHub github = github();
        new IssueReports(github, cache).read(BOT);
        try (var files = Files.walk(cache)) {
            for (Path p : files.sorted((a, b) -> b.compareTo(a)).toList()) {
                if (!p.equals(cache)) Files.delete(p);
            }
        }
        github.asked.clear();
        Reports rebuilt = new IssueReports(github, cache).read(BOT);
        assertTrue(!github.asked.getFirst().contains("since="), github.asked.getFirst());
        assertEquals(2, rebuilt.report().occurrences().size());

        github.down = true;
        Reports offline = new IssueReports(github, cache).read(BOT);
        assertEquals(rebuilt.report().occurrences(), offline.report().occurrences());
        assertTrue(offline.notes().getFirst().startsWith("GitHub could not be read"), offline.notes().toString());
    }

    /** GitHub's list as it serves it: by update time, from {@code since}, a page at a time. */
    private static final class MovingGitHub implements GitHubGet {
        /** Issue number to its update time. */
        final Map<Integer, String> updated = new HashMap<>();
        int asked;

        @Override
        public String get(String path) {
            Map<String, String> query = new HashMap<>();
            for (String pair : path.substring(path.indexOf('?') + 1).split("&")) {
                query.put(pair.substring(0, pair.indexOf('=')),
                        URLDecoder.decode(pair.substring(pair.indexOf('=') + 1), StandardCharsets.UTF_8));
            }
            int size = Integer.parseInt(query.get("per_page"));
            ArrayNode list = JSON.createArrayNode();
            updated.entrySet().stream().filter(e -> e.getValue().compareTo(query.getOrDefault("since", "")) >= 0)
                    .sorted(Map.Entry.<Integer, String>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                    .skip((long) (Integer.parseInt(query.get("page")) - 1) * size).limit(size)
                    .forEach(e -> list.addObject().put("number", e.getKey()).put("state", "open")
                            .put("title", IssueText.title(PROBLEM, SCRUB))
                            .put("body", IssueText.body(PROBLEM, facts("v1"), SCRUB)).put("comments", 0)
                            .put("created_at", "2026-11-01T10:00:00Z").put("updated_at", e.getValue()));
            if (asked++ == 0) updated.put(1, "2026-11-30T00:00:00Z");   // someone comments on the first one
            return list.toString();
        }
    }

    @Test
    void anIssueUpdatedWhileTheListIsReadHidesNoOther() {
        MovingGitHub github = new MovingGitHub();
        for (int n = 1; n <= 250; n++) {
            github.updated.put(n, "2026-11-02T10:%02d:%02dZ".formatted(n / 60, n % 60));
        }
        assertEquals(250, new IssueReports(github, cache).read(BOT).issues().get(PROBLEM.fingerprint()).size());
    }

    @Test
    void moreIssuesOfOneSecondThanAPageHoldsAreAllRead() {
        MovingGitHub github = new MovingGitHub();
        for (int n = 1; n <= 250; n++) github.updated.put(n, "2026-11-02T10:00:00Z");
        github.asked = 1;   // nothing moves
        assertEquals(250, new IssueReports(github, cache).read(BOT).issues().get(PROBLEM.fingerprint()).size());
    }

    private static Problem in(String botClass) {
        return new Problem(botClass + ":3|x.Screens.goTo|warn", Level.WARN, botClass, 3, "x.Screens", "goTo", "Home",
                "stuck", 2, 0, 0, List.of(), 0);
    }

    /** One issue per problem, each scrubbed for {@code user}. */
    private static FakeGitHub reported(Map<Problem, String> userOf) {
        ArrayNode list = JSON.createArrayNode();
        userOf.forEach((p, user) -> list.addObject().put("number", list.size()).put("state", "open").put("title", "t")
                .put("body", IssueText.body(p, facts("v1"), Scrubber.of(null, user, List.of()))).put("comments", 0)
                .put("created_at", "2026-11-01T10:00:00Z").put("updated_at", "2026-11-02T10:00:00Z"));
        FakeGitHub github = new FakeGitHub();
        github.answers.put("repos/author/bot/issues?", list.toString());
        return github;
    }

    @Test
    void theAuthorsOwnReportCountsWithTheOthersOfItsProblem() {
        Map<Problem, String> userOf = new LinkedHashMap<>();
        userOf.put(in("com.ben.mybot.Collect"), "ben");
        userOf.put(new Problem(in("com.ben.mybot.Collect").fingerprint(), Level.WARN, "com.ben.mybot.Collect", 3,
                "x.Screens", "goTo", "Shop", "stuck", 5, 0, 0, List.of(), 0), "ann");
        Reports reports = new IssueReports(reported(userOf), cache).read(BOT);

        String fingerprint = "com.ben.mybot.Collect:3|x.Screens.goTo|warn";
        assertEquals(List.of(1, 2), reports.issues().get(fingerprint).stream().map(Reports.Issue::number).toList());
        assertEquals(1, reports.issues().size());
        assertTrue(reports.report().occurrences().stream().allMatch(o -> o.fingerprint().equals(fingerprint)
                && o.value("botLine").equals("com.ben.mybot.Collect:3")), reports.report().occurrences().toString());
    }

    @Test
    void aNameThatCouldBeTwoIsLeftAsItIs() {
        Map<Problem, String> userOf = new LinkedHashMap<>();
        userOf.put(in("com.ben.mybot.Collect"), "ben");
        userOf.put(in("com.ann.mybot.Collect"), "eve");
        userOf.put(in("com.joe.mybot.Collect"), "eve");
        assertEquals(3, new IssueReports(reported(userOf), cache).read(BOT).issues().size());
    }

    @Test
    void aProblemOfNoBotLineIsNeverTakenForAnother() {
        Map<Problem, String> userOf = new LinkedHashMap<>();
        for (String who : List.of("ben", "ann")) {
            userOf.put(new Problem("unknown|x.Map.said|warn|{to=" + who + "}", Level.WARN, RunFacts.UNKNOWN, -1, "x.Map",
                    "said", RunFacts.UNKNOWN, "stuck", 1, 0, 0, List.of(), 0), "ben");
        }
        assertEquals(2, new IssueReports(reported(userOf), cache).read(BOT).issues().size());
    }

    @Test
    void aFingerprintOfAnyShapeStillReads() {
        Map<Problem, String> userOf = new LinkedHashMap<>();
        for (String f : List.of("a <user>", "a b", "<user>".repeat(40) + "x|", "b".repeat(5_000))) {
            userOf.put(new Problem(f, Level.WARN, "a.B", 3, "x.Map", "said", RunFacts.UNKNOWN, "stuck", 1, 0, 0,
                    List.of(), 0), "ben");
        }
        assertEquals(4, assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> new IssueReports(reported(userOf), cache).read(BOT)).issues().size());
    }

    @Test
    void theJsonAnswerIsTheGoldenOne() throws IOException {
        Reports reports = new IssueReports(github(), cache).read(BOT);
        String json = ReportsText.json(reports, "details.Flow").replace("\r\n", "\n");
        try (InputStream in = IssueReportsTest.class.getResourceAsStream("reports.json")) {
            assertEquals(new String(in.readAllBytes(), StandardCharsets.UTF_8), json);
        }
        assertTrue(ReportsText.text(reports, null).contains("#1 open"));
        assertEquals(0, reports.filtered(Level.ERROR, null).report().occurrences().size());
    }
}
