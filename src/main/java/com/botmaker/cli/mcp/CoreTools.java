// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The core's MCP tools, called by name from the terminal ({@code botmaker bot run}, plan phase 12): a tool's text
 * answer, and whether it was a refusal.
 */
public interface CoreTools extends AutoCloseable {

    /** Ends what the calls went through; nothing to end by default. */
    @Override
    default void close() {
    }

    /**
     * A tool's answer: its text, whether the tool refused or failed, and whether no core gave it (none answered and
     * none could be started; then {@code error} too).
     */
    record Answer(String text, boolean error, boolean unreached) {
        public Answer(String text, boolean error) {
            this(text, error, false);
        }
    }

    /** Calls {@code tool} with {@code arguments} and waits for its answer, {@code wait} at most. */
    Answer call(String tool, Map<String, Object> arguments, Wait wait) throws IOException;

    /** Calls {@code tool}, one of the core's own, and waits as long as it may take. */
    default Answer call(String tool, Map<String, Object> arguments) throws IOException {
        return call(tool, arguments, Wait.of(tool, arguments));
    }

    /** Calls {@code tool}, a plugin's, which may work for longer. */
    default Answer callPlugin(String tool, Map<String, Object> arguments) throws IOException {
        return call(tool, arguments, Wait.PLUGIN);
    }

    /**
     * The longest a call waits for its answer, by what the core does before it gives one. {@link #SEVERAL_RUNS} alone
     * says then that it still waits, and does: a start given up on would be asked for twice.
     */
    enum Wait {
        /** The bot's libraries may have to be downloaded: the core's {@code CoreClient.OPEN_TIMEOUT}. */
        LIBRARIES(Duration.ofMinutes(10)),
        /** The bot is compiled before its runs start: the core's {@code CoreClient.SEVERAL_STILL}. */
        SEVERAL_RUNS(Duration.ofMinutes(5)),
        /** A plugin's tool works as long as it needs: the core's {@code ServedTools.CALL_TIMEOUT}. */
        PLUGIN(Duration.ofMinutes(15)),
        /** The rest answers at once, but a core being started takes up to 30 s ({@code CoreProcess.WAIT}). */
        ANSWER(Duration.ofSeconds(60));

        private final Duration longest;

        Wait(Duration longest) {
            this.longest = longest;
        }

        Duration longest() {
            return longest;
        }

        /** The wait of the core's own {@code tool}, called with {@code arguments}. */
        static Wait of(String tool, Map<String, Object> arguments) {
            return switch (tool) {
                case "open_project", "reload_plugins" -> LIBRARIES;
                case "run_bot" -> arguments.containsKey("runs") ? SEVERAL_RUNS : ANSWER;
                default -> ANSWER;
            };
        }
    }

    /**
     * The tools of BotMaker's core on this computer, through an in-process {@link McpBridge}: the core is found, or
     * started as the last Studio started it, exactly as {@code botmaker mcp-bridge} does it for an MCP client.
     */
    static CoreTools onThisComputer() {
        return new Bridged(McpBridge::onThisComputer);
    }

    /**
     * As {@link #onThisComputer}, but the core only when one answers: none is started, and a call while none answers
     * gets an {@link Answer#unreached} answer.
     */
    static CoreTools runningOnThisComputer() {
        return new Bridged((launch, in, out, poll) -> new McpBridge(McpBridge.fromStudioConfig(McpBridge.coreDir()),
                launch, in, out, poll));
    }

    /** How a {@link Bridged} makes its bridge, given the streams it talks over. */
    @FunctionalInterface
    interface BridgeFactory {
        McpBridge make(Optional<McpBridge.Launch> launch, InputStream in, OutputStream out, Duration poll);
    }

    /**
     * A bridge fed JSON-RPC lines through a queue and read back line by line, no pipe: a piped stream breaks once the
     * thread that wrote last ends, and the bridge answers from short-lived threads.
     */
    final class Bridged implements CoreTools {
        private static final ObjectMapper JSON = new ObjectMapper();
        private final LinkedBlockingQueue<byte[]> lines = new LinkedBlockingQueue<>();
        private final Map<String, CompletableFuture<JsonNode>> waiting = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong();
        /** The longest {@link #close} waits for the bridge to delete its session. */
        private static final Duration CLOSE_WAIT = Duration.ofSeconds(5);
        private final Thread relay;
        private volatile boolean closed;

        public Bridged(BridgeFactory factory) {
            McpBridge bridge = factory.make(Optional.empty(), new QueueInput(lines), new LineOutput(this::answered),
                    Duration.ofSeconds(2));
            relay = Thread.ofVirtual().name("bot-run-bridge").start(() -> {
                try {
                    bridge.run();
                } catch (IOException | RuntimeException ended) {
                    // Told to every call below: none would be answered now.
                } finally {
                    closed = true;
                    waiting.values().forEach(call -> call.completeExceptionally(
                            new IOException("the bridge to BotMaker's core ended")));
                }
            });
        }

        @Override
        public Answer call(String tool, Map<String, Object> arguments, Wait wait) throws IOException {
            String id = "run-" + ids.incrementAndGet();
            ObjectNode request = JSON.createObjectNode().put("jsonrpc", "2.0").put("id", id).put("method", "tools/call");
            request.putObject("params").put("name", tool).set("arguments", JSON.valueToTree(arguments));
            CompletableFuture<JsonNode> answer = new CompletableFuture<>();
            waiting.put(id, answer);
            if (closed) throw new IOException("the bridge to BotMaker's core ended");
            lines.add((JSON.writeValueAsString(request) + "\n").getBytes(StandardCharsets.UTF_8));
            JsonNode reply;
            try {
                reply = wait == Wait.SEVERAL_RUNS
                        ? awaited(answer, wait.longest(), () -> System.err.println("Still starting the runs…"))
                        : answer.get(wait.longest().toSeconds(), TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                throw new IOException(tool + " got no answer within " + wait.longest().toSeconds()
                        + " s; it may still go on in the core");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted waiting for " + tool);
            } catch (ExecutionException e) {
                throw new IOException(e.getCause());
            } finally {
                waiting.remove(id);
            }
            if (reply.has("error")) return new Answer(reply.at("/error/message").asText("failed"), true);
            StringBuilder text = new StringBuilder();
            for (JsonNode part : reply.at("/result/content")) {
                if (!text.isEmpty()) text.append('\n');
                text.append(part.path("text").asText(""));
            }
            return new Answer(text.toString(), reply.at("/result/isError").asBoolean(false),
                    reply.path("result").path("_meta").path(McpBridge.UNREACHED).asBoolean(false));
        }

        /** {@code answer} however long it takes, {@code still} run each {@code every} without it. */
        static <T> T awaited(CompletableFuture<T> answer, Duration every, Runnable still)
                throws InterruptedException, ExecutionException {
            while (true) {
                try {
                    return answer.get(every.toMillis(), TimeUnit.MILLISECONDS);
                } catch (TimeoutException slow) {
                    still.run();
                }
            }
        }

        /**
         * Ends the bridge's input and waits for it to delete its session with the core: a session left behind keeps the
         * bot it opened from the next command's close or quit.
         */
        @Override
        public void close() {
            lines.add(QueueInput.END);
            try {
                relay.join(CLOSE_WAIT);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void answered(String line) {
            try {
                JsonNode message = JSON.readTree(line);
                CompletableFuture<JsonNode> answer = waiting.get(message.path("id").asText(""));
                if (answer != null && !message.has("method")) answer.complete(message);
            } catch (IOException unreadable) {
                // A notification or a line that is not JSON: no call waits on it.
            }
        }
    }

    /** What the bridge reads: each queued line, blocking while none is queued. */
    final class QueueInput extends InputStream {
        /** Queued, it ends the stream; told apart by identity. */
        private static final byte[] END = new byte[0];

        private final LinkedBlockingQueue<byte[]> lines;
        private byte[] current = new byte[0];
        private int at;

        QueueInput(LinkedBlockingQueue<byte[]> lines) {
            this.lines = lines;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] into, int offset, int length) throws IOException {
            if (length == 0) return 0;
            while (at >= current.length) {
                try {
                    current = lines.take();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
                at = 0;
                if (current == END) {
                    // Left queued, so a read after this one ends too.
                    lines.add(END);
                    return -1;
                }
            }
            int count = Math.min(length, current.length - at);
            System.arraycopy(current, at, into, offset, count);
            at += count;
            return count;
        }
    }

    /** What the bridge writes, handed on a line at a time. */
    final class LineOutput extends OutputStream {
        private final Consumer<String> line;
        private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

        LineOutput(Consumer<String> line) {
            this.line = line;
        }

        @Override
        public synchronized void write(int b) {
            if (b == '\n') {
                String text = pending.toString(StandardCharsets.UTF_8);
                pending.reset();
                if (!text.isBlank()) line.accept(text);
            } else {
                pending.write(b);
            }
        }
    }
}
