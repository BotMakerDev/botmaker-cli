// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.catalog.ListingPolicy.Change;
import com.botmaker.cli.catalog.ListingPolicy.Status;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ListingPolicyTest {

    private static final Instant NOW = Instant.parse("2026-10-23T18:00:00Z");
    private static final Change NEW_BOT = new Change("bots/somedev__firestone.json", Status.ADDED);

    @Test
    void a_green_single_entry_merges() {
        assertEquals(ListingPolicy.Kind.MERGE, decide(true, List.of(NEW_BOT), List.of()).decision());
        assertEquals(ListingPolicy.Kind.MERGE, decide(true,
                List.of(new Change("plugins/BotMakerDev__botmaker-sdk.json", Status.REMOVED)), List.of()).decision());
    }

    @Test
    void a_red_check_holds() {
        assertEquals(ListingPolicy.Kind.HOLD, decide(false, List.of(NEW_BOT), List.of()).decision());
    }

    @Test
    void anything_but_one_entry_path_holds() {
        assertEquals(ListingPolicy.Kind.HOLD, decide(true, List.of(NEW_BOT,
                new Change("bots/somedev__other.json", Status.ADDED)), List.of()).decision());
        assertEquals(ListingPolicy.Kind.HOLD, decide(true,
                List.of(new Change(".github/workflows/index.yml", Status.MODIFIED)), List.of()).decision());
        assertEquals(ListingPolicy.Kind.HOLD, decide(true,
                List.of(new Change("bots/somedev__firestone.json", Status.RENAMED)), List.of()).decision());
    }

    @Test
    void renameOfOneEntryChecked() {
        String from = "bots/somedev__firestone.json";
        String to = "bots/newdev__firestone2.json";
        assertEquals(ListingPolicy.Kind.MERGE, decide(true,
                List.of(new Change(to, Status.RENAMED, from)), List.of()).decision());
        assertEquals(ListingPolicy.Kind.MERGE, decide(true, List.of(new Change(from, Status.REMOVED),
                new Change(to, Status.ADDED)), List.of()).decision(), "GitHub saw no rename");
        assertEquals(ListingPolicy.Kind.HOLD, decide(false,
                List.of(new Change(to, Status.RENAMED, from)), List.of()).decision(), "a red check holds");
        assertEquals(ListingPolicy.Kind.HOLD, decide(true, List.of(new Change(
                "plugins/newdev__firestone2.json", Status.RENAMED, from)), List.of()).decision(), "a bot is no plugin");
    }

    @Test
    void a_fourth_new_entry_in_a_day_waits_until_the_oldest_leaves_the_window() {
        Instant oldest = NOW.minus(Duration.ofHours(20));
        ListingPolicy.Decision decision = decide(true, List.of(NEW_BOT),
                List.of(NOW.minus(Duration.ofHours(2)), oldest, NOW.minus(Duration.ofHours(5))));
        assertEquals(ListingPolicy.Kind.WAIT, decision.decision());
        assertEquals(Optional.of(oldest.plus(ListingPolicy.WINDOW)), decision.retryAfter());

        assertEquals(ListingPolicy.Kind.MERGE, decide(true, List.of(NEW_BOT),
                List.of(NOW.minus(Duration.ofHours(30)), NOW.minus(Duration.ofHours(2)))).decision());
    }

    @Test
    void a_copied_entry_counts_as_new() {
        assertEquals(ListingPolicy.Kind.WAIT, decide(true,
                List.of(new Change("bots/somedev__firestone.json", Status.COPIED)),
                List.of(NOW, NOW, NOW)).decision());
    }

    @Test
    void an_update_is_never_limited() {
        assertEquals(ListingPolicy.Kind.MERGE, decide(true,
                List.of(new Change("bots/somedev__firestone.json", Status.MODIFIED)),
                List.of(NOW, NOW, NOW)).decision());
    }

    @Test
    void a_publishers_change_merges_without_the_daily_limit() {
        assertEquals(ListingPolicy.Kind.MERGE, decide(true,
                List.of(new Change(Publishers.FILE, Status.MODIFIED)), List.of(NOW, NOW, NOW)).decision());
        ListingPolicy.Decision stale = decide(List.of(new Change(Publishers.FILE, Status.MODIFIED)),
                false, true);
        assertEquals(ListingPolicy.Kind.HOLD, stale.decision(), "main's publishers.json moved since the branch");
        assertTrue(stale.announce(), "the author is told: the check runs show green");
        assertEquals(ListingPolicy.Kind.HOLD, decide(List.of(new Change(Publishers.FILE, Status.MODIFIED)),
                true, false).decision(), "an author who is no admin on main now");
        assertEquals(ListingPolicy.Kind.HOLD, decide(false,
                List.of(new Change(Publishers.FILE, Status.MODIFIED)), List.of()).decision());
        assertEquals(ListingPolicy.Kind.HOLD, decide(true, List.of(new Change(Publishers.FILE,
                Status.MODIFIED), NEW_BOT), List.of()).decision());
    }

    @Test
    void an_entry_checked_against_old_ranks_merges_only_for_an_admin_of_main() {
        Change edit = new Change("plugins/BotMakerDev__botmaker-sdk.json", Status.MODIFIED);
        assertEquals(ListingPolicy.Kind.HOLD, decide(List.of(edit), false, false).decision(),
                "possibly passed as an admin demoted since");
        assertEquals(ListingPolicy.Kind.MERGE, decide(List.of(edit), false, true).decision());
        assertEquals(ListingPolicy.Kind.MERGE, decide(List.of(edit), true, false).decision());
    }

    @Test
    void the_facts_file_reads_and_the_decision_prints_as_the_workflow_expects() throws IOException {
        ListingPolicy.Facts facts = ListingPolicy.Facts.read("""
                {"author":"somedev","checksPassed":true,"now":"2026-10-23T18:00:00Z",
                 "changes":[{"path":"bots/somedev__firestone.json","status":"added","additions":1}],
                 "recentNewEntries":[],"publishersCurrent":true,"authorAdmin":false}
                """);
        String json = ListingPolicy.decide(facts).toJson();
        assertTrue(json.startsWith("{\"decision\":\"merge\""), json);
        ListingPolicy.Facts older = ListingPolicy.Facts.read("""
                {"author":"somedev","checksPassed":true,"changes":[{"path":"bots/somedev__firestone.json",
                 "status":"added"}]}
                """);
        assertEquals(ListingPolicy.Kind.HOLD, ListingPolicy.decide(older).decision(),
                "facts without the ranks' state hold: a stale entry-facts.sh never merges on old ranks");
    }

    @Test
    void a_change_reads_its_status_from_the_facts_and_a_word_it_does_not_know_counts_as_new() throws IOException {
        ListingPolicy.Facts facts = ListingPolicy.Facts.read("""
                {"author":"somedev","checksPassed":true,"publishersCurrent":true,
                 "changes":[{"path":"bots/a__b.json","status":"copied"},{"path":"bots/a__b.json","status":"Modified"},
                 {"path":"bots/a__b.json","status":"unchanged"},{"path":"bots/a__b.json"}]}
                """);
        assertEquals(List.of(Status.COPIED, Status.MODIFIED, Status.UNKNOWN, Status.UNKNOWN),
                facts.changes().stream().map(Change::status).toList());
        assertEquals(ListingPolicy.Kind.WAIT,
                decide(true, List.of(new Change("bots/a__b.json", Status.UNKNOWN)), List.of(NOW, NOW, NOW)).decision());
    }

    @Test
    void an_advisory_merges_for_an_admin_on_main_and_is_never_removed() {
        Change filed = new Change("advisories/BMA-2026-0001.json", Status.ADDED);
        assertEquals(ListingPolicy.Kind.MERGE, decide(List.of(filed), false, true).decision());
        assertEquals(ListingPolicy.Kind.MERGE, decide(List.of(new Change(
                "advisories/BMA-2026-0001.json", Status.MODIFIED)), true, true).decision());
        assertEquals(ListingPolicy.Kind.HOLD, decide(List.of(filed), true, false).decision(), "demoted since");
        assertEquals(ListingPolicy.Kind.HOLD, decide(List.of(new Change(
                "advisories/BMA-2026-0001.json", Status.REMOVED)), true, true).decision());
        assertEquals(ListingPolicy.Kind.HOLD, decide(List.of(new Change(
                "advisories/notes.json", Status.ADDED)), true, true).decision(), "not an advisory's name");
    }

    private static ListingPolicy.Decision decide(boolean green, List<Change> changes,
                                                 List<Instant> recent) {
        return ListingPolicy.decide(new ListingPolicy.Facts("somedev", green, NOW, changes, recent, true, true));
    }

    private static ListingPolicy.Decision decide(List<Change> changes, boolean publishersCurrent,
                                                 boolean authorAdmin) {
        return ListingPolicy.decide(new ListingPolicy.Facts("somedev", true, NOW, changes, List.of(),
                publishersCurrent, authorAdmin));
    }
}
