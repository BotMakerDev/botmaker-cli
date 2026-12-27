// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.mcp;

import com.botmaker.cli.ai.AiTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * BotMaker's core over stdio, for a client that would otherwise lose its tools each time the core restarts: the core
 * serves them on a loopback HTTP endpoint, and a client marks such a server failed until the user reconnects it by
 * hand. This process is the client's server instead, for the client's whole session, and a thin one (2026-11-28, the
 * user's call): it forwards each message to the core over one MCP session, and adds only {@code start_studio}.
 *
 * <ul>
 *   <li>No core answers: a client's request starts one ({@link CoreStart}, a core that is ending waited out first);
 *       a start that fails is the one answer, and {@code tools/list} lists {@code start_studio} alone.</li>
 *   <li>The core restarted: a new session is opened with it, a call the old one never received is sent again once,
 *       and the client is told {@code notifications/tools/list_changed}, so it lists the tools again.</li>
 *   <li>A session left behind, the bridge's end among them, is deleted, so the core pushes nothing to the dead.</li>
 * </ul>
 *
 * The endpoint and its token are read from the core's {@code mcp.json} at each connect, so neither sits in the
 * client's config, and the token goes only to a core that proved it holds it. Studio's own tools join and leave as
 * Studio attaches to the core. Requests from the core to the client (sampling, roots) are not relayed.
 */
public final class McpBridge {

    /** Where Studio listens and the token it wants; {@link #fromStudioConfig} reads them. */
    public record Upstream(URI url, String token) {
        @Override
        public String toString() {
            return "Upstream[" + url + "]"; // never the token
        }
    }

    /**
     * How start_studio starts Studio: {@code command} run in {@code dir}, and {@code projectArg} the argument it takes
     * for a project to open, {@code %s} standing for the project's name; what it prints goes to {@code log}.
     */
    public record Launch(List<String> command, Path dir, String projectArg, Path log, Map<String, String> environment) {
        public Launch {
            command = List.copyOf(command);
            environment = Map.copyOf(environment);
        }

        /** {@code command} with its output in Studio's cache folder, beside its {@code mcp.json}. */
        public static Launch of(List<String> command, Path dir, String projectArg) {
            return of(command, dir, projectArg, Map.of());
        }

        /** {@link #of(List, Path, String)} with variables added to Studio's own environment. */
        public static Launch of(List<String> command, Path dir, String projectArg, Map<String, String> environment) {
            return new Launch(command, dir, projectArg, cacheRoot().resolve("studio-run.log"), environment);
        }
    }

    /**
     * Starts BotMaker's core when none answers (plan phase 11, {@link CoreProcess}); empty once one answers, else the
     * sentence saying why not.
     */
    @FunctionalInterface
    public interface CoreStart {
        CoreStart NONE = Optional::empty;

        Optional<String> start();
    }

    /** The bridge's own tool, listed beside Studio's: it answers while Studio is down. */
    static final String START = "start_studio";
    /** Studio's tool that closes it; it answers before Studio has closed ({@code UiTools.quit}). */
    static final String QUIT = "quit_studio";
    /** How long start_studio, after a quit_studio this bridge passed on, waits for that Studio to leave the core. */
    private static final Duration CLOSING = Duration.ofMinutes(1);
    /** Studio's sandbox home ({@code AppPaths.HOME_ENV}). */
    static final String HOME_ENV = "BOTMAKER_HOME";
    /** Studio's flag for its {@code ui} tool ({@code UiTools.FLAG_ENV}). */
    static final String UI_ENV = "BOTMAKER_MCP_UI";
    /** How long start_studio waits for Studio's endpoint; a dev Studio compiles first. */
    private static final Duration STARTING = Duration.ofMinutes(3);
    /** How long start_studio watches a Studio that starts on its bot list, serving nothing, before it answers. */
    private static final Duration SHOWING = Duration.ofSeconds(20);

    /** The core's tool that opens a bot, and makes it the one the session's calls naming none mean. */
    private static final String OPEN = "open_project";
    /** The core's tool that closes one. */
    private static final String CLOSE = "close_project";
    /** Studio's tool that shows a bot in its window, and makes the session follow that window. */
    private static final String SHOW = "show_project";
    /** The tools that act on no current bot, or choose one: made even while it could not be opened again. */
    private static final Set<String> NEEDS_NO_BOT = Set.of(OPEN, SHOW, "list_projects", "list_bots",
            "create_project", "core_status", "quit_core", "device", "ui", "plugin_engine", QUIT);

    /** The {@code _meta} key of a tool call's answer that no core gave: none answered, and none was started. */
    static final String UNREACHED = "botmaker/unreached";
    /** A call's answer when no core answers and this bridge was given no way to start one. */
    static final String DOWN = "BotMaker's core is not running, and this bridge has no way to start one. start_studio "
            + "starts Studio, and its core; the tools come back by themselves.";
    /** How long after a failed start of the core the bridge says why, instead of trying again. */
    private static final Duration START_AGAIN = Duration.ofSeconds(10);
    /** {@code CoreServer.INFO}: what a core is, its clients counted. */
    static final String INFO = "/core";
    private static final String SESSION = "Mcp-Session-Id";
    /**
     * The header that tells the core which bot a session works on from its start, as {@link #botHeader} writes it. It
     * opens nothing and holds nothing: the bot is another's, an explore run's for one of its workers.
     */
    public static final String BOT = "Botmaker-Bot";
    /** The variable that gives {@code botmaker mcp-bridge} that bot's folder; unset, the session follows Studio. */
    public static final String BOT_ENV = "BOTMAKER_BOT";
    /** Studio's {@code McpEndpoint.HELLO}. */
    static final String HELLO = "/mcp-hello";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String FALLBACK_PROTOCOL = "2025-06-18";

    private volatile Supplier<Optional<Upstream>> upstream;
    private final Optional<Launch> launch;
    private volatile CoreStart coreStart;
    /** The bot this session works on until it opens or shows another; empty, it follows Studio. */
    private final Optional<Path> bot;
    /**
     * The user's own core folder for {@link #onThisComputer}, null for a bridge that never moves: start_studio moves
     * the core it talks to into the sandbox home it is given, and back here when it is given none.
     */
    private final Path ownCore;
    /** The core folder it talks to now: {@link #ownCore} until {@link #follow} moves it. */
    private Path followed;
    /** Why the last start of the core failed, and when; null after none failed. Under {@link #starting}. */
    private String startFailed;
    private long startFailedAt;
    private final Object starting = new Object();
    private final InputStream in;
    private final OutputStream out;
    private final Duration poll;
    /** The longest the bridge's own requests (initialize, ping) wait; a tool call waits as long as it runs. */
    private static final Duration QUICK = Duration.ofSeconds(5);

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).build();
    /** What {@link #answers} looks with, before any bridge exists. */
    private static final HttpClient PROBE = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicLong ids = new AtomicLong();

    private volatile ObjectNode clientInit;
    /** The environment of the Studio this bridge last started; null before it started one. */
    private volatile Map<String, String> launchedWith;
    /** When this bridge last passed on a quit_studio ({@link System#nanoTime}); 0 when it has not. */
    private volatile long quitAt;
    /** The client said it is initialized: it may be told the tools changed. */
    private volatile boolean initialized;
    private volatile Connection connection;
    /**
     * The bots this session opened and did not close, as it named them, in the order it last opened them: a new core
     * session opens them again. Guarded by itself.
     */
    private final List<String> bots = new ArrayList<>();
    /**
     * The one of {@link #bots} the session's calls naming none mean, the last of them; null once it closed it, when
     * those calls follow Studio. Guarded by {@link #bots}.
     */
    private String current;
    /** Why a new core session's calls naming no bot would not mean what they did; null while they would. */
    private volatile String lost;

    /** The open session with the core. */
    private record Connection(Upstream upstream, String session, String protocol, JsonNode init) {}

    /** The core answered that it knows no such session: it restarted, or ended the session. */
    private static final class SessionLost extends IOException {
        SessionLost() {
            super("session lost");
        }
    }

    /** Nothing was sent: no core proved itself where the session was, so a request may go again to the next one. */
    private static final class NotSent extends IOException {
        NotSent(IOException why) {
            super(why.getMessage(), why);
        }
    }

    /**
     * @param launch how start_studio starts Studio; empty, it says how to tell the bridge
     * @param poll how often Studio is looked for while it is down, and checked while it is up
     */
    public McpBridge(Supplier<Optional<Upstream>> upstream, Optional<Launch> launch, InputStream in, OutputStream out,
            Duration poll) {
        this(upstream, launch, CoreStart.NONE, in, out, poll);
    }

    /** @param coreStart starts BotMaker's core when a client's request finds none answering */
    public McpBridge(Supplier<Optional<Upstream>> upstream, Optional<Launch> launch, CoreStart coreStart,
            InputStream in, OutputStream out, Duration poll) {
        this(upstream, launch, coreStart, null, Optional.empty(), in, out, poll);
    }

    /** @param bot the folder of the bot the session's calls naming none mean, open or not ({@link #BOT}) */
    public McpBridge(Supplier<Optional<Upstream>> upstream, Optional<Launch> launch, Optional<Path> bot,
            InputStream in, OutputStream out, Duration poll) {
        this(upstream, launch, CoreStart.NONE, null, bot, in, out, poll);
    }

    private McpBridge(Supplier<Optional<Upstream>> upstream, Optional<Launch> launch, CoreStart coreStart,
            Path ownCore, Optional<Path> bot, InputStream in, OutputStream out, Duration poll) {
        this.upstream = upstream;
        this.launch = launch;
        this.coreStart = coreStart;
        this.ownCore = ownCore;
        this.followed = ownCore;
        this.bot = bot;
        this.in = in;
        this.out = out;
        this.poll = poll;
    }

    /**
     * The bridge {@code botmaker mcp-bridge} runs: the core in {@link #coreDir}, started as the last Studio did when none
     * answers, and moved to a sandbox's core once start_studio is given its home.
     */
    public static McpBridge onThisComputer(Optional<Launch> launch, InputStream in, OutputStream out, Duration poll) {
        return onThisComputer(launch, Optional.empty(), in, out, poll);
    }

    /** As {@link #onThisComputer(Optional, InputStream, OutputStream, Duration)}, its session working on {@code bot}. */
    public static McpBridge onThisComputer(Optional<Launch> launch, Optional<Path> bot, InputStream in,
            OutputStream out, Duration poll) {
        Path dir = coreDir();
        return new McpBridge(fromStudioConfig(dir), launch, coreProcess(dir, launch), dir, bot, in, out, poll);
    }

    /** {@code bot}'s folder as {@link #BOT} carries it: a URI, since a header takes ASCII only. */
    static String botHeader(Path bot) {
        return bot.toAbsolutePath().normalize().toUri().toASCIIString();
    }

    /** The folder {@link #BOT}'s value names. Throws {@link IllegalArgumentException} for one it does not write. */
    public static Path botOf(String header) {
        try {
            return Path.of(URI.create(header)).toAbsolutePath().normalize();
        } catch (FileSystemNotFoundException elsewhere) {
            throw new IllegalArgumentException(elsewhere);
        }
    }

    /**
     * The core folder a Studio started with {@code asked} ties to: its sandbox home's, else {@code own}. Without the
     * way back, a start without a home after one with a home would wait on the sandbox's core, which that Studio never
     * reaches (2026-11-25).
     */
    static Path coreFor(Map<String, String> asked, Path own) {
        String home = asked.get(HOME_ENV);
        return home == null ? own : Path.of(home).resolve("core");
    }

    /** The core in {@code dir}, its command made from the checkout start_studio runs, when no Studio saved one. */
    private static CoreStart coreProcess(Path dir, Optional<Launch> launch) {
        Supplier<Optional<Upstream>> there = fromStudioConfig(dir);
        // A Launch with a dir is a checkout's dev Studio (--umbrella); a packaged one's has none.
        return new CoreProcess(dir, () -> answers(there), () -> ending(there), launch.map(Launch::dir));
    }

    /** From now on the core in {@code dir}: the one a Studio started with a sandbox home uses. */
    void follow(Path dir) {
        synchronized (this) {
            // Another core serves other folders: the bots open on the one left stay there.
            if (!dir.equals(followed)) {
                forgetBots();
                followed = dir;
            }
            upstream = fromStudioConfig(dir);
            coreStart = coreProcess(dir, launch);
            Connection was = connection;
            connection = null;
            if (was != null) Thread.ofVirtual().start(() -> delete(was));
        }
        // Outside the monitor: connectOrStart holds starting while it connects.
        synchronized (starting) {
            startFailed = null;
        }
    }

    /** Relays until the client closes stdin. */
    public void run() throws IOException {
        Thread watcher = Thread.ofVirtual().name("mcp-bridge-watch").start(this::watch);
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.isBlank()) continue;
                JsonNode message;
                try {
                    message = json.readTree(line);
                } catch (IOException unreadable) {
                    continue;
                }
                if (message instanceof ObjectNode object) {
                    Thread.ofVirtual().start(() -> receive(object));
                }
            }
        } finally {
            watcher.interrupt();
            // The client's session ends with it: the core would keep this one, and push to it, until it is swept.
            Connection last = connection;
            connection = null;
            if (last != null) delete(last);
        }
    }

    /**
     * The core's MCP in {@code dir} ({@link #coreDir}): the token {@code mcp.json} holds, on the port {@code core.json}
     * says the running core took, else the one {@code mcp.json} asks for; empty when no token was ever saved.
     */
    public static Supplier<Optional<Upstream>> fromStudioConfig(Path dir) {
        ObjectMapper json = new ObjectMapper();
        return () -> {
            Path file = dir.resolve("mcp.json");
            try {
                if (!Files.isRegularFile(file)) return Optional.empty();
                JsonNode config = json.readTree(file.toFile());
                String token = config.path("token").asText("");
                if (token.isBlank()) return Optional.empty();
                int port = config.path("port").asInt(7431);
                Path core = dir.resolve("core.json");
                if (Files.isRegularFile(core)) port = json.readTree(core.toFile()).path("port").asInt(port);
                return Optional.of(new Upstream(URI.create("http://127.0.0.1:" + port + "/mcp"), token));
            } catch (IOException unreadable) {
                return Optional.empty();
            }
        };
    }

    /**
     * Where the user's core keeps its files, as Studio's {@code CoreEdits.coreDir} finds them: {@code core} in the
     * sandbox {@code $BOTMAKER_HOME} names, else BotMaker's cache folder.
     */
    public static Path coreDir() {
        String home = System.getenv(HOME_ENV);
        if (home != null && !home.isBlank()) return Path.of(home.strip()).toAbsolutePath().normalize().resolve("core");
        return cacheRoot();
    }

    /** BotMaker's cache folder, where Studio's {@code mcp.json} and the logs of a Studio started from here are. */
    public static Path cacheRoot() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            String local = System.getenv("LOCALAPPDATA");
            return local == null || local.isBlank() ? Path.of(System.getProperty("user.home"), "BotMaker", ".cache")
                    : Path.of(local, "BotMaker", ".cache");
        }
        if (os.contains("mac")) return Path.of(System.getProperty("user.home"), "Library", "Caches", "botmaker");
        String xdg = System.getenv("XDG_CACHE_HOME");
        return xdg != null && !xdg.isEmpty() ? Path.of(xdg, "botmaker")
                : Path.of(System.getProperty("user.home"), ".cache", "botmaker");
    }

    // --- from the client ---

    private void receive(ObjectNode message) {
        String method = message.path("method").asText(null);
        boolean request = message.has("id") && method != null;
        try {
            if (!request) {
                // initialized is ours to send Studio, at each connect; the rest goes on while Studio runs.
                if ("notifications/initialized".equals(method)) initialized = true;
                else if (connection != null) send(message);
            } else if (method.equals("initialize")) {
                clientInit = message.path("params") instanceof ObjectNode p ? p : json.createObjectNode();
                Connection now = connectOrStart();
                reply(message, now != null ? announced(now.init()) : localInit());
            } else if (method.equals("ping")) {
                reply(message, json.createObjectNode());
            } else if (method.equals("tools/call") && START.equals(message.path("params").path("name").asText())) {
                JsonNode arguments = message.path("params").path("arguments");
                reply(message, start(arguments.path("project").asText(""), arguments.path("home").asText(""),
                        arguments.path("ui").isBoolean() ? arguments.path("ui").asBoolean() : null));
            } else {
                if (method.equals("tools/call") && QUIT.equals(message.path("params").path("name").asText())) {
                    quitAt = System.nanoTime();
                }
                forward(message);
            }
        } catch (IOException | RuntimeException failed) {
            if (request) error(message, failed.getMessage());
        }
    }

    private void forward(ObjectNode message) throws IOException {
        for (int attempt = 0; attempt < 2; attempt++) {
            Connection now = connection != null ? connection : connectOrStart();
            if (now == null) {
                down(message);
                return;
            }
            // After the connect, which is what finds the bot lost.
            String refused = lost;
            if (refused != null && meansTheCurrentBot(message)) {
                reply(message, toolText(refused, true));
                return;
            }
            try {
                JsonNode answer = send(now, message, null);
                if (answer == null) return;
                noted(message, answer);
                // The first page only: start_studio once in the whole list.
                if (message.path("method").asText().equals("tools/list") && !message.path("params").has("cursor")
                        && answer.path("result").path("tools") instanceof ArrayNode listed) {
                    listed.add(startTool());
                }
                write(answer);
                return;
            } catch (SessionLost lost) {
                dropped(now);
                if (connect() != null) toolsChanged();
            } catch (NotSent gone) {
                // The core it went to is gone, and never had it: the next one, found or started, gets it.
                dropped(now);
            } catch (IOException broke) {
                dropped(now);
                broken(message, broke);
                return;
            }
        }
        down(message);
    }

    /** What a request gets that a core was sent and gave no answer to: why, never that no core runs. */
    private void broken(ObjectNode message, IOException broke) throws IOException {
        String why = "The call to BotMaker's core broke: "
                + (broke.getMessage() == null ? broke.toString() : broke.getMessage()) + ".";
        switch (message.path("method").asText()) {
            case "tools/list" -> reply(message, startAlone());
            case "tools/call" -> reply(message, toolText(why + " The call may have been carried out.", true));
            default -> error(message, why);
        }
    }

    /** The tool list while no core gives one. */
    private JsonNode startAlone() {
        return json.createObjectNode().set("tools", json.createArrayNode().add(startTool()));
    }

    /** Whether {@code message} calls a tool on the bot the session works on, naming none. */
    private static boolean meansTheCurrentBot(JsonNode message) {
        JsonNode params = message.path("params");
        return message.path("method").asText().equals("tools/call")
                && !NEEDS_NO_BOT.contains(params.path("name").asText())
                && params.path("arguments").path("project").asText("").isBlank();
    }

    /** Keeps {@link #bots} to what the session's calls, answered without a refusal, opened and closed. */
    private void noted(JsonNode request, JsonNode answer) {
        if (!request.path("method").asText().equals("tools/call") || !succeeded(answer)) return;
        JsonNode arguments = request.path("params").path("arguments");
        switch (request.path("params").path("name").asText()) {
            case OPEN -> {
                String path = arguments.path("path").asText("");
                if (path.isBlank()) return;
                synchronized (bots) {
                    bots.remove(path);
                    bots.add(path);
                    current = path;
                }
                lost = null;
            }
            case CLOSE -> {
                String named = arguments.path("project").asText("");
                synchronized (bots) {
                    // Unnamed, it closed the bot the session works on.
                    bots.removeIf(each -> named.isBlank() ? each.equals(current) : sameBot(each, named));
                    if (current != null && !bots.contains(current)) current = null;
                }
            }
            // The session follows Studio's window from here, not a bot of its own.
            case SHOW -> forgetBots();
            default -> {
            }
        }
    }

    private void forgetBots() {
        synchronized (bots) {
            bots.clear();
            current = null;
        }
        lost = null;
    }

    private static boolean succeeded(JsonNode answer) {
        return answer != null && answer.has("result") && !answer.path("result").path("isError").asBoolean();
    }

    /** Whether {@code named}, a bot's folder or its folder's name, is the bot opened as {@code opened}. */
    private static boolean sameBot(String opened, String named) {
        Path first = Path.of(opened).normalize();
        Path second = Path.of(named).normalize();
        if (first.equals(second)) return true;
        return !(first.isAbsolute() && second.isAbsolute()) && first.getFileName() != null
                && first.getFileName().equals(second.getFileName());
    }

    /**
     * Opens in {@code now}, a new session no request uses yet, the bots this session had open, the current one
     * last, so a restarted core's calls still mean it. One that does not open is forgotten. When it is the current
     * one, or the session had closed that, the calls naming no bot are refused, saying why ({@link #lost}): the new
     * session would take them to another. Whether there was any to open. Throws when the core is gone or ended the
     * session, which says nothing about the bot.
     */
    private boolean reopen(Connection now) throws IOException {
        List<String> again;
        String mine;
        synchronized (bots) {
            again = List.copyOf(bots);
            mine = current;
        }
        for (String bot : again) {
            ObjectNode call = json.createObjectNode().put("jsonrpc", "2.0")
                    .put("id", "bridge-" + ids.incrementAndGet()).put("method", "tools/call");
            call.putObject("params").put("name", OPEN).putObject("arguments").put("path", bot);
            String why;
            try {
                JsonNode answer = send(now, call, null);
                if (succeeded(answer)) continue;
                why = answer == null ? "" : answer.path("result").path("content").path(0).path("text")
                        .asText(answer.path("error").path("message").asText(""));
            } catch (SessionLost | NotSent gone) {
                throw gone;
            } catch (IOException broke) {
                // Dropped as a refused one is: an open that breaks the call would break every connect after it.
                why = broke.getMessage();
            }
            synchronized (bots) {
                bots.remove(bot);
                if (bot.equals(current)) current = null;
            }
            if (bot.equals(mine)) {
                lost = bot + " could not be opened again after BotMaker's core restarted (" + why + "). open_project "
                        + "opens it, or another; until then name the bot of each call by project.";
            }
        }
        if (mine == null && lost == null && !again.isEmpty()) {
            lost = "BotMaker's core restarted after this session closed the bot it worked on. open_project opens one, "
                    + "show_project follows Studio; until then name the bot of each call by project.";
        }
        return !again.isEmpty();
    }

    /** What a request gets while no core answers: why the bridge could not start one, when it tried. */
    private void down(ObjectNode message) throws IOException {
        String why;
        synchronized (starting) {
            why = startFailed != null ? startFailed : DOWN;
        }
        switch (message.path("method").asText()) {
            case "tools/list" -> reply(message, startAlone());
            case "tools/call" -> {
                ObjectNode answer = toolText(why, true);
                // Told apart from a tool's own refusal by an in-process client (CoreTools.Answer.unreached).
                answer.putObject("_meta").put(UNREACHED, true);
                reply(message, answer);
            }
            default -> error(message, why);
        }
    }

    /**
     * A session with the core, starting one first when none answers (plan phase 11): a client's request, never the
     * watcher, starts it, and not again within {@link #START_AGAIN} of a start that failed.
     */
    private Connection connectOrStart() {
        Connection now = connect();
        if (now != null) return now;
        synchronized (starting) {
            now = connect();
            if (now != null) return now;
            if (startFailed != null && System.nanoTime() - startFailedAt < START_AGAIN.toNanos()) return null;
            Optional<String> failed = coreStart.start();
            startFailed = failed.orElse(null);
            startFailedAt = System.nanoTime();
            return failed.isPresent() ? null : connect();
        }
    }

    /** Whether a core answers where {@code upstream} says and proves it holds the token: {@link CoreProcess}'s wait. */
    public static boolean answers(Supplier<Optional<Upstream>> upstream) {
        Optional<Upstream> where = upstream.get();
        if (where.isEmpty()) return false;
        try {
            provenStudio(PROBE, where.get());
            return true;
        } catch (IOException notOurs) {
            return false;
        }
    }

    /**
     * Whether the core where {@code upstream} says is ending ({@code CoreServer.Info.ending}): it still answers, but
     * takes no new session and leaves the port soon; asked only of a core that proved it holds the token.
     */
    static boolean ending(Supplier<Optional<Upstream>> upstream) {
        Optional<Upstream> where = upstream.get();
        if (where.isEmpty()) return false;
        try {
            provenStudio(PROBE, where.get());
            HttpRequest request = HttpRequest.newBuilder(where.get().url().resolve(INFO)).timeout(QUICK)
                    .header("Authorization", "Bearer " + where.get().token()).GET().build();
            HttpResponse<String> answer = PROBE.send(request, HttpResponse.BodyHandlers.ofString());
            return answer.statusCode() == 200 && new ObjectMapper().readTree(answer.body()).path("ending").asBoolean();
        } catch (IOException gone) {
            return false;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Refuses unless what answers where {@code to} says proves it holds the token, before anything is sent with it:
     * {@code botmaker core}'s feed and dashboard link ask it first.
     *
     * @throws java.net.ConnectException when nothing answers there
     */
    public static void proven(Upstream to) throws IOException {
        provenStudio(PROBE, to);
    }

    /**
     * Whether Studio is on the core: it has a channel open ({@code CoreServer.Info.clients}). A server with no
     * {@link #INFO}, an older Studio's own endpoint, is Studio itself.
     */
    private boolean studioAttached(Connection now) {
        HttpRequest request = HttpRequest.newBuilder(now.upstream().url().resolve(INFO)).timeout(QUICK)
                .header("Authorization", "Bearer " + now.upstream().token()).GET().build();
        try {
            HttpResponse<String> answer = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (answer.statusCode() != 200) return true;
            return json.readTree(answer.body()).path("clients").asInt(0) > 0;
        } catch (IOException unreadable) {
            return true;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    private ObjectNode localInit() {
        ObjectNode result = json.createObjectNode();
        result.put("protocolVersion", clientInit.path("protocolVersion").asText(FALLBACK_PROTOCOL));
        result.putObject("capabilities").putObject("tools").put("listChanged", true);
        result.putObject("serverInfo").put("name", AiTool.SERVER).put("version", "bridge");
        result.put("instructions", "BotMaker's core is not running, and could not be started now. start_studio "
                + "starts Studio and its core; the tools appear here once it runs.");
        return result;
    }

    /** Studio's own answer, saying the tool list may change: it does each time Studio comes back. */
    private ObjectNode announced(JsonNode init) {
        ObjectNode result = init.deepCopy();
        result.withObjectProperty("capabilities").withObjectProperty("tools").put("listChanged", true);
        return result;
    }

    // --- start_studio ---

    /** start_studio as the client lists it. */
    private ObjectNode startTool() {
        ObjectNode tool = json.createObjectNode().put("name", START).put("description", "Start BotMaker Studio on "
                + "this computer and wait until its tools answer; quit_studio closes it. Says so when it runs already.");
        ObjectNode schema = tool.putObject("inputSchema").put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.putObject("project").put("type", "string")
                .put("description", "a project under ~/BotMakerProjects to open; left out, the bot list");
        properties.putObject("home").put("type", "string")
                .put("description", "a sandbox folder for Studio's projects, settings and bots (BOTMAKER_HOME)");
        properties.putObject("ui").put("type", "boolean")
                .put("description", "serve the ui tool over Studio's own windows (BOTMAKER_MCP_UI); true when left "
                        + "out, false to start a Studio without it");
        return tool;
    }

    /**
     * The environment start_studio adds for {@code home} and {@code ui}: nothing for neither. {@code ui} null leaves
     * Studio's own default, which serves the ui tool in a dev Studio (2026-12-02); false says it off.
     */
    public static Map<String, String> environment(String home, Boolean ui) {
        Map<String, String> out = new LinkedHashMap<>();
        if (!home.isBlank()) out.put(HOME_ENV, Path.of(home.strip()).toAbsolutePath().normalize().toString());
        if (ui != null) out.put(UI_ENV, ui ? "1" : "0");
        return out;
    }

    /** start_studio: Studio started, or found running, and its tools listed again once its endpoint answers. */
    private ObjectNode start(String project, String home, Boolean ui) {
        Map<String, String> asked = environment(home, ui);
        Connection already = connect();
        if (already != null && studioAttached(already) && quitAt != 0) {
            // A Studio told to quit still holds its channel while it closes: wait it out rather than call it running.
            long until = quitAt + CLOSING.toNanos();
            while (already != null && studioAttached(already) && System.nanoTime() < until) {
                try {
                    Thread.sleep(poll);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    break;
                }
                already = connect();
            }
            quitAt = 0;
        }
        if (already != null && studioAttached(already)) {
            // A sandbox asked of a Studio this bridge did not start with it would be the user's real folders.
            if (!asked.isEmpty() && !asked.equals(launchedWith)) {
                return toolText("Studio runs already, but not with that home and ui: quit_studio, then start_studio "
                        + "again.", true);
            }
            return toolText("Studio runs already.", false);
        }
        if (launch.isEmpty()) {
            return toolText("The bridge was not told how to start Studio: give mcp-bridge --umbrella <checkout> (a "
                    + "dev Studio, through javafx:run) or --studio <command>, or set BOTMAKER_UMBRELLA or "
                    + "BOTMAKER_STUDIO.", true);
        }
        // A sandbox Studio's core keeps its files under its home, the user's Studio under the user's: talk to that one.
        if (ownCore != null) follow(coreFor(asked, ownCore));
        Launch how = launch.get();
        List<String> argv = new ArrayList<>(how.command());
        if (!project.isBlank()) argv.add(how.projectArg().formatted(project.strip()));
        Path log = how.log();
        Process process;
        try {
            Files.createDirectories(log.getParent());
            // Never this process's stdout: that is the protocol.
            ProcessBuilder builder = new ProcessBuilder(argv).directory(how.dir() == null ? null : how.dir().toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().putAll(how.environment());
            builder.environment().putAll(asked);
            process = builder.start();
            launchedWith = asked;
        } catch (IOException failed) {
            return toolText("Studio did not start: " + failed.getMessage(), true);
        }
        // Studio ties to the core once it has something to serve: a project, or the ui tool. On the bot list with
        // neither it serves nothing, so the wait is short. A dev Studio serves the ui tool unless told not to.
        boolean ties = !project.isBlank() || !Boolean.FALSE.equals(ui);
        long until = System.nanoTime() + (ties ? STARTING : SHOWING).toNanos();
        while (System.nanoTime() < until) {
            Connection now = connect();
            if (now != null && studioAttached(now)) {
                toolsChanged();
                return toolText("Studio runs; its tools are listed again.", false);
            }
            if (!process.isAlive()) {
                return toolText("Studio stopped as it started (exit " + process.exitValue() + "); what it printed "
                        + "is in " + log + ".", true);
            }
            try {
                Thread.sleep(poll);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (!ties) {
            return toolText("Studio started on its bot list, which serves no tools until a project opens or its "
                    + "Assistant tab serves; what it printed is in " + log + ".", false);
        }
        return toolText("Studio started, but has not reached BotMaker's core yet; what it printed is in " + log
                + ". Its tools come back by themselves once it does.", true);
    }

    private ObjectNode toolText(String text, boolean error) {
        ObjectNode result = json.createObjectNode();
        result.putArray("content").addObject().put("type", "text").put("text", text);
        if (error) result.put("isError", true);
        return result;
    }

    // --- to Studio ---

    /** Opens a session with Studio; null while it does not answer. */
    private synchronized Connection connect() {
        if (connection != null) return connection;
        Optional<Upstream> where = upstream.get();
        if (where.isEmpty()) return null;
        ObjectNode init = json.createObjectNode().put("jsonrpc", "2.0").put("id", "bridge-" + ids.incrementAndGet())
                .put("method", "initialize");
        ObjectNode params = clientInit != null ? clientInit.deepCopy() : json.createObjectNode();
        if (!params.has("protocolVersion")) params.put("protocolVersion", FALLBACK_PROTOCOL);
        if (!params.has("capabilities")) params.putObject("capabilities");
        if (!params.has("clientInfo")) params.putObject("clientInfo").put("name", "botmaker-mcp-bridge");
        init.set("params", params);
        try {
            HttpResponse<Stream<String>> response = http.send(post(where.get(), null, null, init, QUICK),
                    HttpResponse.BodyHandlers.ofLines());
            String session = response.headers().firstValue(SESSION).orElse(null);
            JsonNode answer = answerTo(init, response, null);
            if (response.statusCode() != 200 || answer == null || !answer.has("result")) return null;
            JsonNode result = answer.get("result");
            Connection now = new Connection(where.get(), session, result.path("protocolVersion")
                    .asText(FALLBACK_PROTOCOL), result);
            ObjectNode initialized = json.createObjectNode().put("jsonrpc", "2.0")
                    .put("method", "notifications/initialized");
            http.send(post(now.upstream(), now.session(), now.protocol(), initialized, QUICK),
                    HttpResponse.BodyHandlers.discarding());
            boolean reopened;
            try {
                reopened = reopen(now);
            } catch (IOException gone) {
                // Nothing will use this session: ended, so it holds none of the bots it did open.
                Thread.ofVirtual().start(() -> delete(now));
                return null;
            }
            connection = now;
            Thread.ofVirtual().name("mcp-bridge-listen").start(() -> listen(now));
            // The bots open again bring their plugins' tools.
            if (reopened) toolsChanged();
            return now;
        } catch (IOException unreachable) {
            return null;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** Sends a notification or a response to Studio, answering nothing back. */
    private void send(ObjectNode message) throws IOException {
        Connection now = connection;
        if (now == null) return;
        try {
            http.send(post(now.upstream(), now.session(), now.protocol(), message, QUICK),
                    HttpResponse.BodyHandlers.discarding());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Studio's answer to {@code request}, its notifications on the way written to the client; {@code timeout} null
     * waits as long as the request runs.
     */
    private JsonNode send(Connection now, ObjectNode request, Duration timeout) throws IOException {
        try {
            HttpResponse<Stream<String>> response = http.send(post(now.upstream(), now.session(), now.protocol(),
                    request, timeout), HttpResponse.BodyHandlers.ofLines());
            int status = response.statusCode();
            if (status / 100 != 2) {
                response.body().close();
                if (status == 404 && now.session() != null) throw new SessionLost();
                // 401 after the token changed, or Studio failing: the next connect reads mcp.json again.
                throw new IOException("it answered HTTP " + status);
            }
            JsonNode answer = answerTo(request, response, null);
            if (answer == null && request.has("id")) {
                throw new IOException("it answered HTTP " + response.statusCode() + " and no result");
            }
            return answer;
        } catch (ConnectException refused) {
            // Gone since it proved itself: it never had the request.
            throw new NotSent(refused);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped");
        }
    }

    /**
     * Refuses unless what answers on {@code to}'s port proves it holds the token: Studio's {@code /mcp-hello} signs a
     * fresh nonce with it. Asked before each request, so a process that took the port while Studio was down is
     * never handed the token.
     */
    private static void provenStudio(HttpClient http, Upstream to) throws IOException {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String nonce = HexFormat.of().formatHex(bytes);
        HttpRequest hello = HttpRequest.newBuilder(to.url().resolve(HELLO + "?nonce=" + nonce)).timeout(QUICK).GET()
                .build();
        try {
            HttpResponse<String> answer = http.send(hello, HttpResponse.BodyHandlers.ofString());
            byte[] expected = proof(to.token(), to.url().getPort(), nonce).getBytes(StandardCharsets.UTF_8);
            if (answer.statusCode() != 200
                    || !MessageDigest.isEqual(expected, answer.body().strip().getBytes(StandardCharsets.UTF_8))) {
                throw new IOException("What answers on " + to.url().getPort() + " is not this computer's Studio");
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped");
        }
    }

    /**
     * HMAC-SHA256 of {@code <port>:<nonce>} under {@code token}, in hex, as the core's {@code McpEndpoint.proof} makes it
     * on the port it was asked on: a proof relayed from another port fails.
     */
    public static String proof(String token, int port, String nonce) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((port + ":" + nonce).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is missing from this Java", e);
        }
    }

    private HttpRequest post(Upstream to, String session, String protocol, JsonNode body, Duration timeout)
            throws IOException {
        try {
            provenStudio(http, to);
        } catch (IOException unproven) {
            throw new NotSent(unproven);
        }
        HttpRequest.Builder request = HttpRequest.newBuilder(to.url())
                .header("Authorization", "Bearer " + to.token())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (session != null) request.header(SESSION, session);
        bot.ifPresent(folder -> request.header(BOT, botHeader(folder)));
        if (protocol != null) request.header("MCP-Protocol-Version", protocol);
        if (timeout != null) request.timeout(timeout);
        return request.build();
    }

    /**
     * The response to {@code request} in Studio's answer, plain JSON or an event stream; whatever else the stream
     * carries before it (progress, logs) goes to the client, only while {@code from} is the open session (null:
     * always).
     */
    private JsonNode answerTo(JsonNode request, HttpResponse<Stream<String>> response, Connection from)
            throws IOException {
        try (Stream<String> body = response.body()) {
            boolean events = response.headers().firstValue("Content-Type").orElse("").contains("text/event-stream");
            if (!events) {
                String text = String.join("\n", (Iterable<String>) body::iterator);
                return text.isBlank() ? null : json.readTree(text);
            }
            JsonNode id = request.get("id");
            StringBuilder data = new StringBuilder();
            Iterator<String> lines = body.iterator();
            while (lines.hasNext()) {
                String line = lines.next();
                if (line.startsWith("data:")) {
                    if (!data.isEmpty()) data.append('\n');
                    data.append(line.substring(5).strip());
                } else if (line.isEmpty() && !data.isEmpty()) {
                    JsonNode message = json.readTree(data.toString());
                    data.setLength(0);
                    if (id != null && id.equals(message.get("id")) && !message.has("method")) return message;
                    if (from == null || connection == from) write(message);
                }
            }
            return data.isEmpty() ? null : json.readTree(data.toString());
        } catch (UncheckedIOException cut) {
            // How a stream of lines tells that its connection ended early.
            throw cut.getCause();
        }
    }

    /**
     * Studio's own messages, outside any request (a plugin added, its tools changed), relayed while {@code now} is
     * the open session; a stream Studio closes is opened again, one a dropped session kept is no longer relayed.
     */
    private void listen(Connection now) {
        HttpRequest.Builder request = HttpRequest.newBuilder(now.upstream().url())
                .header("Authorization", "Bearer " + now.upstream().token())
                .header("Accept", "text/event-stream")
                .header("MCP-Protocol-Version", now.protocol())
                .GET();
        if (now.session() != null) request.header(SESSION, now.session());
        while (connection == now) {
            try {
                provenStudio(http, now.upstream());
                HttpResponse<Stream<String>> response = http.send(request.build(),
                        HttpResponse.BodyHandlers.ofLines());
                if (response.statusCode() != 200) {
                    response.body().close();
                    return;    // no such stream offered: requests' own streams carry what Studio says
                }
                answerTo(json.createObjectNode(), response, now);
                Thread.sleep(poll);
            } catch (IOException | RuntimeException ended) {
                return;    // Studio stopped: the watcher finds out
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // --- watching ---

    /** Looks for Studio while it is down, and checks it while it is up: a restart gets a new session. */
    private void watch() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(poll);
            } catch (InterruptedException stopped) {
                return;
            }
            if (!initialized) continue;    // the client has not started yet: it lists on its own
            try {
                check();
            } catch (RuntimeException failed) {
                // A bad mcp.json or an odd answer: looked at again on the next round.
            }
        }
    }

    private void check() {
        Connection now = connection;
        if (now == null) {
            if (connect() != null) toolsChanged();
            return;
        }
        ObjectNode ping = json.createObjectNode().put("jsonrpc", "2.0").put("id", "bridge-" + ids.incrementAndGet())
                .put("method", "ping");
        try {
            send(now, ping, QUICK);
        } catch (SessionLost lost) {
            dropped(now);
            if (connect() != null) toolsChanged();
        } catch (IOException unreachable) {
            dropped(now);
        }
    }

    /** {@code was} is no longer the session: deleted off this thread, as a core that restarted answers 404 at once. */
    private synchronized void dropped(Connection was) {
        if (connection != was) return;
        connection = null;
        Thread.ofVirtual().start(() -> delete(was));
    }

    /**
     * Ends {@code was} in the core that holds it ({@code DELETE}, the streamable transport's own end of a session):
     * proven first, and nothing said when that core is gone already.
     */
    private void delete(Connection was) {
        if (was.session() == null) return;
        try {
            provenStudio(http, was.upstream());
            HttpRequest request = HttpRequest.newBuilder(was.upstream().url()).timeout(QUICK)
                    .header("Authorization", "Bearer " + was.upstream().token()).header(SESSION, was.session())
                    .header("MCP-Protocol-Version", was.protocol()).DELETE().build();
            http.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (IOException gone) {
            // No core there now, or another: its sessions are not this one.
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private void toolsChanged() {
        try {
            write(json.createObjectNode().put("jsonrpc", "2.0").put("method", "notifications/tools/list_changed"));
        } catch (IOException closed) {
            // The client went away; stdin's end stops the bridge.
        }
    }

    // --- to the client ---

    private void reply(JsonNode request, JsonNode result) throws IOException {
        ObjectNode answer = json.createObjectNode().put("jsonrpc", "2.0");
        answer.set("id", request.get("id"));
        answer.set("result", result);
        write(answer);
    }

    private void error(JsonNode request, String message) {
        ObjectNode answer = json.createObjectNode().put("jsonrpc", "2.0");
        answer.set("id", request.get("id"));
        answer.putObject("error").put("code", -32000).put("message", message == null ? DOWN : message);
        try {
            write(answer);
        } catch (IOException closed) {
            // The client went away.
        }
    }

    private void write(JsonNode message) throws IOException {
        byte[] line = (json.writeValueAsString(message) + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (out) {
            out.write(line);
            out.flush();
        }
    }
}
