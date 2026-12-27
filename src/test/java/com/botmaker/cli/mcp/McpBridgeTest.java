// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bridge against a fake Studio that starts late, stops, and comes back with new sessions. */
class McpBridgeTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final BlockingQueue<JsonNode> fromBridge = new LinkedBlockingQueue<>();
    private PipedOutputStream toBridge;
    private FakeStudio studio;
    private Thread bridge;
    private McpBridge mcp;

    @AfterEach
    void stop() throws IOException {
        if (studio != null) studio.stop();
        if (toBridge == null) return;    // a test that started no bridge
        toBridge.close();
        bridge.interrupt();
    }

    @Test
    void studioDownThenUpThenRestartedKeepsTheClientConnected() throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        start(port);

        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\","
                + "\"capabilities\":{},\"clientInfo\":{\"name\":\"test\"}}}");
        JsonNode init = answer(1);
        assertTrue(init.at("/result/capabilities/tools/listChanged").asBoolean(), "the client is told to listen");
        send("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");

        send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"open\"}}");
        JsonNode down = answer(2);
        assertTrue(down.at("/result/isError").asBoolean());
        assertEquals(McpBridge.DOWN, down.at("/result/content/0/text").asText());

        studio = new FakeStudio(port, "a");
        assertNotNull(notice(), "Studio up: the client is told the tools changed");
        send("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}");
        JsonNode up = answer(3);
        assertEquals("open", up.at("/result/tools/0/name").asText(), "listed by Studio, over its stream");
        assertEquals(McpBridge.START, up.at("/result/tools/1/name").asText(), "the bridge's own beside Studio's");

        studio.stop();
        send("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/list\"}");
        JsonNode down4 = answer(4);
        assertEquals(McpBridge.START, down4.at("/result/tools/0/name").asText(), "no core: start_studio alone");
        assertEquals(1, down4.at("/result/tools").size(), "no list kept from the core that stopped");

        studio = new FakeStudio(port, "b");
        send("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"tools/call\",\"params\":{\"name\":\"open\"}}");
        assertEquals("opened by b", answer(5).at("/result/content/0/text").asText(), "a new session, the call made");

        send("{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"tools/call\",\"params\":{\"name\":\"start_studio\"}}");
        assertEquals("Studio runs already.", answer(6).at("/result/content/0/text").asText());
        // A Studio this bridge did not start on a sandbox is the user's own: a sandbox asked of it is refused.
        send("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{\"name\":\"start_studio\","
                + "\"arguments\":{\"home\":\"/tmp/sandbox\"}}}");
        assertTrue(answer(7).at("/result/isError").asBoolean());
    }

    @Test
    void aCallTheStoppedCoreNeverGotGoesToTheCoreStartedNext() throws Exception {
        int port = freePort();
        studio = new FakeStudio(port, "a");
        start(port, Optional.empty(), () -> {
            try {
                studio = new FakeStudio(port, "b");
                return Optional.empty();
            } catch (IOException e) {
                return Optional.of(e.getMessage());
            }
        }, Duration.ofHours(1));
        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}");
        answer(1);
        // No notifications/initialized: the watcher stays still, so the session with a stays the bridge's.
        studio.stop();
        send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"open\"}}");
        assertEquals("opened by b", answer(2).at("/result/content/0/text").asText(),
                "the first call after the core stopped, made on the next one");
    }

    @Test
    void aStartJustAfterQuitStudioWaitsForTheClosingStudioToLeave(@TempDir Path dir) throws Exception {
        int port = freePort();
        studio = new FakeStudio(port, "a");
        start(port, Optional.of(new McpBridge.Launch(List.of("sh", "-c", "exit 4"), null, "%s",
                dir.resolve("studio-run.log"), Map.of())));
        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}");
        answer(1);
        send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"quit_studio\"}}");
        answer(2);
        // quit_studio answers before Studio has closed: its channel stays a while.
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(800);
            } catch (InterruptedException stopped) {
                return;
            }
            studio.clients = 0;
        });
        send("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"start_studio\"}}");
        assertTrue(answer(3).at("/result/content/0/text").asText().startsWith("Studio stopped as it started (exit 4)"),
                "started once the closing Studio left, not answered 'runs already'");
    }

    @Test
    void theBridgesEndDeletesItsSession() throws Exception {
        int port = freePort();
        studio = new FakeStudio(port, "a");
        start(port);
        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}");
        answer(1);
        toBridge.close();
        assertEquals("a", studio.deleted.poll(10, TimeUnit.SECONDS), "the core is told the session ended");
    }

    @Test
    void startStudioSaysWhenStudioStopsAsItStarts(@TempDir Path dir) throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        start(port, Optional.of(new McpBridge.Launch(List.of("false"), null, "%s", dir.resolve("studio-run.log"), Map.of())));
        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"start_studio\"}}");
        JsonNode stopped = answer(1);
        assertTrue(stopped.at("/result/isError").asBoolean());
        assertTrue(stopped.at("/result/content/0/text").asText().startsWith("Studio stopped as it started (exit 1)"));
    }

    @Test
    void startStudioHandsStudioItsSandboxAndTheUiFlag(@TempDir Path dir) throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        Path seen = dir.resolve("seen.txt");
        start(port, Optional.of(new McpBridge.Launch(List.of("sh", "-c",
                "printf '%s %s' \"$BOTMAKER_HOME\" \"$BOTMAKER_MCP_UI\" > '" + seen + "'; exit 3"), null, "%s",
                dir.resolve("studio-run.log"), Map.of())));
        Path sandbox = dir.resolve("sandbox");
        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"start_studio\","
                + "\"arguments\":{\"home\":\"" + sandbox + "\",\"ui\":true}}}");
        assertTrue(answer(1).at("/result/content/0/text").asText().startsWith("Studio stopped as it started (exit 3)"));
        assertEquals(sandbox + " 1", Files.readString(seen));
    }

    @Test
    void aStartWithoutAHomeGoesBackToTheUsersCore(@TempDir Path dir) {
        Path own = dir.resolve("cache");
        Path sandbox = dir.resolve("sandbox");
        assertEquals(sandbox.resolve("core"), McpBridge.coreFor(McpBridge.environment(sandbox.toString(), true), own));
        assertEquals(own, McpBridge.coreFor(McpBridge.environment("", true), own));
    }

    @Test
    void aBotsFolderComesBackFromItsHeader() {
        Path bot = Path.of("/bots/Épée x Bâton");
        String header = McpBridge.botHeader(bot);
        assertTrue(header.chars().allMatch(c -> c > ' ' && c < 127), header);
        assertEquals(bot, McpBridge.botOf(header));
        assertThrows(IllegalArgumentException.class, () -> McpBridge.botOf("not a folder"));
        assertThrows(IllegalArgumentException.class, () -> McpBridge.botOf("nowhere:/bots/a"));
    }

    @Test
    void uiOffIsSaidSinceADevStudioServesItByDefault() {
        assertEquals(Map.of(), McpBridge.environment("", null), "left out: Studio's default, the ui tool served");
        assertEquals(Map.of("BOTMAKER_MCP_UI", "0"), McpBridge.environment("", false));
        assertEquals(Map.of("BOTMAKER_MCP_UI", "1"), McpBridge.environment(" ", true));
    }

    @Test
    void startStudioUntoldSaysHowToTellIt() throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        start(port);
        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"start_studio\"}}");
        assertTrue(answer(1).at("/result/content/0/text").asText().contains("--umbrella"));
    }

    @Test
    void aNewCoreGetsTheSessionsBotsAgain() throws Exception {
        int port = initialized();
        call(2, "open_project", "{\"path\":\"/bots/a\"}");
        call(3, "open_project", "{\"path\":\"/bots/b\"}");

        restart(port);
        call(4, "run_state", "{}");

        assertEquals(List.of("open_project /bots/a", "open_project /bots/b", "run_state "), studio.calls);
    }

    @Test
    void aClosedOrFailedOpenIsNotOpenedAgain() throws Exception {
        int port = initialized();
        call(2, "open_project", "{\"path\":\"/bots/a\"}");
        call(3, "open_project", "{\"path\":\"/bots/b\"}");
        studio.failing.add("/bots/gone");
        call(4, "open_project", "{\"path\":\"/bots/gone\"}");
        call(5, "close_project", "{\"project\":\"a\"}");

        restart(port);
        call(6, "run_state", "{}");

        assertEquals(List.of("open_project /bots/b", "run_state "), studio.calls);
    }

    /** An unnamed close, or following Studio again, leaves nothing for a new core to open. */
    @Test
    void anUnnamedCloseOrShowProjectForgetsTheBots() throws Exception {
        int port = initialized();
        call(2, "open_project", "{\"path\":\"/bots/a\"}");
        call(3, "close_project", "{}");
        restart(port);
        call(4, "run_state", "{}");
        assertEquals(List.of("run_state "), studio.calls);

        call(5, "open_project", "{\"path\":\"/bots/a\"}");
        call(6, "show_project", "{\"path\":\"/bots/b\"}");
        restart(port);
        call(7, "run_state", "{}");
        assertEquals(List.of("run_state "), studio.calls);
    }

    /** The new core would take an unnamed call to another bot: refused until the session says which. */
    @Test
    void aBotThatCannotBeOpenedAgainRefusesTheCallsNamingNone() throws Exception {
        int port = initialized();
        call(2, "open_project", "{\"path\":\"/bots/a\"}");

        restart(port);
        studio.failing.add("/bots/a");
        JsonNode refused = call(3, "run_state", "{}");
        assertTrue(refused.at("/result/isError").asBoolean(), refused.toString());
        assertTrue(refused.at("/result/content/0/text").asText().startsWith("/bots/a could not be opened again"),
                refused.toString());
        assertTrue(call(4, "close_project", "{}").at("/result/isError").asBoolean(), "an unnamed close too");
        call(5, "run_state", "{\"project\":\"b\"}");
        assertFalse(call(8, "device", "{}").at("/result/isError").asBoolean(), "a tool of no bot");
        assertFalse(call(9, "list_bots", "{}").at("/result/isError").asBoolean(), "a tool of no bot");
        call(6, "open_project", "{\"path\":\"/bots/b\"}");
        assertFalse(call(7, "run_state", "{}").at("/result/isError").asBoolean());

        assertEquals(List.of("open_project /bots/a", "run_state ", "device ", "list_bots ", "open_project /bots/b",
                "run_state "), studio.calls);
    }

    /** With its current bot closed the session follows Studio: after a restart no bot opened again takes those calls. */
    @Test
    void closingTheCurrentBotMakesNoOtherCurrentAfterARestart() throws Exception {
        int port = initialized();
        call(2, "open_project", "{\"path\":\"/bots/a\"}");
        call(3, "open_project", "{\"path\":\"/bots/b\"}");
        call(4, "close_project", "{}");

        restart(port);
        JsonNode refused = call(5, "run_state", "{}");
        assertTrue(refused.at("/result/content/0/text").asText().startsWith("BotMaker's core restarted"),
                refused.toString());
        assertFalse(call(6, "run_state", "{\"project\":\"a\"}").at("/result/isError").asBoolean());
        assertEquals(List.of("open_project /bots/a", "run_state "), studio.calls);

        call(7, "open_project", "{\"path\":\"/bots/b\"}");
        call(8, "close_project", "{\"project\":\"b\"}");
        restart(port);
        assertTrue(call(9, "run_state", "{}").at("/result/isError").asBoolean(), "closed by name too");
        assertEquals(List.of("open_project /bots/a"), studio.calls);
    }

    /** An open that gets no answer is dropped like a refused one, never tried before every later call. */
    @Test
    void anOpenThatBreaksTheCallIsNotTriedForever() throws Exception {
        int port = initialized();
        call(2, "open_project", "{\"path\":\"/bots/a\"}");
        call(3, "open_project", "{\"path\":\"/bots/b\"}");

        restart(port);
        studio.broken.add("/bots/b");
        JsonNode refused = call(4, "run_state", "{}");
        assertTrue(refused.at("/result/content/0/text").asText().startsWith("/bots/b could not be opened again"),
                refused.toString());
        assertFalse(call(5, "run_state", "{\"project\":\"a\"}").at("/result/isError").asBoolean());

        assertEquals(List.of("open_project /bots/a", "open_project /bots/b", "run_state "), studio.calls);
    }

    /** The core had the call: what broke is said, it is not made again, and it is not told as a missing core. */
    @Test
    void aCallThatBrokeAfterItWasSentSaysItMayHaveBeenCarriedOut() throws Exception {
        initialized();
        studio.cut.add("/bots/cut");
        studio.cutHalfway.add("/bots/halfway");
        studio.broken.add("/bots/broken");

        int id = 2;
        for (String path : List.of("/bots/cut", "/bots/halfway", "/bots/broken")) {
            JsonNode failed = call(id++, "run_bot", "{\"path\":\"" + path + "\"}");
            String text = failed.at("/result/content/0/text").asText();
            assertTrue(failed.at("/result/isError").asBoolean(), failed.toString());
            assertTrue(text.endsWith("The call may have been carried out."), failed.toString());
            assertFalse(text.contains("not running"), text);
            assertFalse(failed.at("/result/_meta").has(McpBridge.UNREACHED), failed.toString());
            if (path.equals("/bots/broken")) assertTrue(text.contains("HTTP 500"), text);
        }
        assertEquals(List.of("run_bot /bots/cut", "run_bot /bots/halfway", "run_bot /bots/broken"), studio.calls,
                "each made once");
        assertFalse(call(id, "run_state", "{}").at("/result/isError").asBoolean(), "the next call goes through");
    }

    @Test
    void aListThatBrokeStillOffersToStartStudio() throws Exception {
        initialized();
        studio.brokenList = true;
        send("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}");
        JsonNode listed = answer(2);
        assertEquals(McpBridge.START, listed.at("/result/tools/0/name").asText(), listed.toString());
    }

    /** start_studio's sandbox core never opens the bots of the core left behind. */
    @Test
    void anotherCoresFolderGetsNoneOfTheBots(@TempDir Path sandbox) throws Exception {
        initialized();
        call(2, "open_project", "{\"path\":\"/bots/a\"}");
        int port = freePort();
        Files.writeString(sandbox.resolve("mcp.json"), "{\"token\":\"t\",\"port\":" + port + "}");
        studio.stop();
        studio = new FakeStudio(port, "sandbox");

        mcp.follow(sandbox);
        call(3, "run_state", "{}");

        assertEquals(List.of("run_state "), studio.calls);
    }

    /** A fake core on a free port, with the client's session initialized and no watcher stirring. */
    private int initialized() throws Exception {
        int port = freePort();
        studio = new FakeStudio(port, "a");
        start(port);
        send("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}");
        answer(1);
        return port;
    }

    private void restart(int port) throws IOException {
        studio.stop();
        studio = new FakeStudio(port, "s" + System.nanoTime());
    }

    private JsonNode call(int id, String tool, String arguments) throws Exception {
        send("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                + "\",\"arguments\":" + arguments + "}}");
        return answer(id);
    }

    private void start(int port) throws IOException {
        start(port, Optional.empty());
    }

    private static int freePort() throws IOException {
        try (ServerSocket free = new ServerSocket(0)) {
            return free.getLocalPort();
        }
    }

    private void start(int port, Optional<McpBridge.Launch> launch) throws IOException {
        start(port, launch, McpBridge.CoreStart.NONE, Duration.ofMillis(50));
    }

    private void start(int port, Optional<McpBridge.Launch> launch, McpBridge.CoreStart coreStart, Duration poll)
            throws IOException {
        PipedInputStream in = new PipedInputStream(1 << 16);
        toBridge = new PipedOutputStream(in);
        OutputStream out = new OutputStream() {
            private final StringBuilder line = new StringBuilder();

            @Override
            public void write(int b) {
                if (b != '\n') {
                    line.append((char) b);
                    return;
                }
                try {
                    fromBridge.add(JSON.readTree(line.toString()));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                line.setLength(0);
            }
        };
        McpBridge.Upstream at = new McpBridge.Upstream(URI.create("http://127.0.0.1:" + port + "/mcp"), "t");
        mcp = new McpBridge(() -> Optional.of(at), launch, coreStart, in, out, poll);
        bridge = Thread.ofVirtual().start(() -> {
            try {
                mcp.run();
            } catch (IOException ended) {
                // stdin closed by the test
            }
        });
    }

    private void send(String line) throws IOException {
        toBridge.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        toBridge.flush();
    }

    private JsonNode answer(int id) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < end) {
            JsonNode next = fromBridge.poll(100, TimeUnit.MILLISECONDS);
            if (next != null && next.path("id").asInt(-1) == id) return next;
        }
        throw new AssertionError("no answer to " + id);
    }

    private JsonNode notice() throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < end) {
            JsonNode next = fromBridge.poll(100, TimeUnit.MILLISECONDS);
            if (next != null && "notifications/tools/list_changed".equals(next.path("method").asText())) return next;
        }
        return null;
    }

    /** A Studio speaking streamable HTTP: a session per initialize, one answer as JSON and one as an event stream. */
    private static final class FakeStudio {
        private final HttpServer server;
        private final String session;
        /** The sessions a client deleted. */
        final BlockingQueue<String> deleted = new LinkedBlockingQueue<>();
        /** The clients the core's {@code /core} answer counts: Studio's channel. */
        volatile int clients = 1;
        /** Each tool call made on it, as its name and the {@code path} argument it had. */
        final List<String> calls = new CopyOnWriteArrayList<>();
        /** The paths a call is refused for. */
        final Set<String> failing = ConcurrentHashMap.newKeySet();
        /** The paths a call gets no answer for, only an HTTP error. */
        final Set<String> broken = ConcurrentHashMap.newKeySet();
        /** The paths whose call is taken and its connection closed, with no answer. */
        final Set<String> cut = ConcurrentHashMap.newKeySet();
        /** The paths whose call is taken and its connection closed in the middle of the answer. */
        final Set<String> cutHalfway = ConcurrentHashMap.newKeySet();
        /** Whether {@code tools/list} gets an HTTP error. */
        volatile boolean brokenList;

        FakeStudio(int port, String session) throws IOException {
            this.session = session;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            server.createContext("/mcp", this::handle);
            server.createContext(McpBridge.INFO, exchange -> reply(exchange, 200, "application/json",
                    "{\"clients\":" + clients + ",\"ending\":false}"));
            server.createContext(McpBridge.HELLO, exchange -> {
                String nonce = exchange.getRequestURI().getQuery().substring("nonce=".length());
                reply(exchange, 200, "text/plain", McpBridge.proof("t", port, nonce));
            });
            server.start();
        }

        void stop() {
            server.stop(0);
        }

        private void handle(HttpExchange exchange) throws IOException {
            if (!"Bearer t".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                reply(exchange, 401, null, "");
                return;
            }
            if (exchange.getRequestMethod().equals("GET")) {
                reply(exchange, 405, null, "");
                return;
            }
            if (exchange.getRequestMethod().equals("DELETE")) {
                deleted.add(String.valueOf(exchange.getRequestHeaders().getFirst("Mcp-Session-Id")));
                reply(exchange, 200, null, "");
                return;
            }
            JsonNode request = JSON.readTree(exchange.getRequestBody());
            String method = request.path("method").asText();
            if (method.equals("initialize")) {
                exchange.getResponseHeaders().add("Mcp-Session-Id", session);
                reply(exchange, 200, "application/json", "{\"jsonrpc\":\"2.0\",\"id\":" + request.get("id")
                        + ",\"result\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{\"tools\":{}},"
                        + "\"serverInfo\":{\"name\":\"botmaker-studio\",\"version\":\"1\"}}}");
                return;
            }
            if (!session.equals(exchange.getRequestHeaders().getFirst("Mcp-Session-Id"))) {
                reply(exchange, 404, null, "");
                return;
            }
            if (!request.has("id")) {
                reply(exchange, 202, null, "");
                return;
            }
            String path = request.at("/params/arguments/path").asText();
            if (method.equals("tools/call")) calls.add(request.at("/params/name").asText() + " " + path);
            if (broken.contains(path) || brokenList && method.equals("tools/list")) {
                reply(exchange, 500, null, "");
                return;
            }
            if (cut.contains(path)) {
                exchange.close();
                return;
            }
            if (cutHalfway.contains(path)) {
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                // More than is written: a chunked answer would be ended properly by the close.
                exchange.sendResponseHeaders(200, 1000);
                exchange.getResponseBody().write("event: message\ndata: {".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                exchange.close();
                return;
            }
            String result = switch (method) {
                case "tools/list" -> "{\"tools\":[{\"name\":\"open\",\"inputSchema\":{\"type\":\"object\"}}]}";
                case "tools/call" -> "{\"content\":[{\"type\":\"text\",\"text\":\"opened by " + session + "\"}]"
                        + (failing.contains(path) ? ",\"isError\":true}" : "}");
                default -> "{}";
            };
            String message = "{\"jsonrpc\":\"2.0\",\"id\":" + request.get("id") + ",\"result\":" + result + "}";
            reply(exchange, 200, "text/event-stream", "event: message\ndata: " + message + "\n\n");
        }

        private static void reply(HttpExchange exchange, int status, String type, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            if (type != null) exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    @Test
    void theCoreItBridgesToPrintsWithoutItsToken() {
        assertEquals("Upstream[http://127.0.0.1:7/mcp]",
                new McpBridge.Upstream(URI.create("http://127.0.0.1:7/mcp"), "a-token").toString());
    }
}
