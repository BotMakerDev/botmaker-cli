// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.mcp;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreToolsTest {

    /** A real bridge that finds no core and starts none: its answer is the bridge's, told apart from a refusal. */
    @Test
    void aBridgeWithNoCoreAnswersUnreached() throws Exception {
        CoreTools tools = new CoreTools.Bridged((launch, in, out, poll) -> new McpBridge(Optional::empty, launch, in,
                out, poll));
        CoreTools.Answer answer = tools.call("reload_plugins", Map.of());
        assertTrue(answer.error() && answer.unreached(), answer.toString());
        assertTrue(answer.text().startsWith("BotMaker's core is not running"), answer.text());
    }

    /** As long as the core's own clients wait for the same work. */
    @Test
    void aCallWaitsAsLongAsItsToolMayTake() {
        assertEquals(Duration.ofMinutes(10), longest("open_project", Map.of("path", "/bots/a")));
        assertEquals(Duration.ofMinutes(10), longest("reload_plugins", Map.of()));
        assertEquals(Duration.ofMinutes(5), longest("run_bot", Map.of("runs", 3)));
        assertEquals(Duration.ofSeconds(60), longest("run_bot", Map.of("project", "/bots/a")));
        assertEquals(Duration.ofSeconds(60), longest("read_trace", Map.of()));
        assertEquals(Duration.ofMinutes(15), CoreTools.Wait.PLUGIN.longest());
    }

    @Test
    void aSlowStartOfSeveralRunsIsWaitedFor() throws Exception {
        CompletableFuture<String> answer = new CompletableFuture<>();
        AtomicInteger said = new AtomicInteger();

        assertEquals("2 of 2 started", CoreTools.Bridged.awaited(answer, Duration.ofMillis(5), () -> {
            if (said.incrementAndGet() == 3) answer.complete("2 of 2 started");
        }));

        assertEquals(3, said.get());
    }

    private static Duration longest(String tool, Map<String, Object> arguments) {
        return CoreTools.Wait.of(tool, arguments).longest();
    }

    @Test
    void aToolsOwnRefusalIsReached() {
        assertFalse(new CoreTools.Answer("No project is open.", true).unreached());
    }
}
