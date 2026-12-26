// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How each AI tool is started: pointed at Studio's endpoint or at {@code mcp-bridge}, denied direct edits in its
 * own vocabulary, and never with the token on its command line.
 */
class AiToolTest {

    private static final String TOKEN = "s3cr3t-token";
    private static final String URL = "http://127.0.0.1:7431/mcp";
    /** A Windows path, so the TOML and JSON escapes are exercised. */
    private static final List<String> BRIDGE = List.of("C:\\Java\\bin\\java.exe", "-jar", "C:\\bm\\cli.jar", "mcp-bridge");
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path dir;

    private AiTool.Connection http() {
        return new AiTool.Connection.Http(URL, TOKEN, dir);
    }

    private AiTool.Connection stdio() {
        return new AiTool.Connection.Stdio(BRIDGE, dir);
    }

    private AiTool.Launch launch(AiTool tool, boolean allowShell) throws IOException {
        return launch(tool, http(), allowShell);
    }

    private AiTool.Launch launch(AiTool tool, AiTool.Connection connection, boolean allowShell) throws IOException {
        AiTool.Launch launch = tool.launch(Path.of("/opt/" + tool.executable()), connection, allowShell);
        assertEquals(Path.of("/opt/" + tool.executable()).toString(), launch.command().getFirst());
        assertTrue(launch.command().stream().noneMatch(a -> a.contains(TOKEN)),
                tool + " put the token on its command line: " + launch.command());
        return launch;
    }

    private JsonNode privateJson(Path file) throws IOException {
        assertTrue(Files.isRegularFile(file), file + " was not written");
        if (!System.getProperty("os.name").toLowerCase().startsWith("windows")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)),
                    "the file holds the token and must be the user's only");
        }
        return JSON.readTree(file.toFile());
    }

    private static List<String> strings(JsonNode array) {
        return JSON.convertValue(array, JSON.getTypeFactory().constructCollectionType(List.class, String.class));
    }

    @Test
    void idsAreStableAndTheParseIsTotal() {
        Set<String> ids = new HashSet<>();
        for (AiTool tool : AiTool.values()) {
            assertTrue(ids.add(tool.id()), "duplicate id " + tool.id());
            assertEquals(tool, AiTool.fromId(tool.id()));
        }
        assertEquals(AiTool.UNKNOWN, AiTool.fromId("cursor"));
        assertEquals(AiTool.UNKNOWN, AiTool.fromId(null));
        assertFalse(AiTool.offered().contains(AiTool.UNKNOWN));
    }

    @Test
    void claudeCodeGetsTheEndpointAndLosesItsEditTools() throws IOException {
        List<String> command = launch(AiTool.CLAUDE_CODE, false).command();
        int deny = command.indexOf("--disallowedTools");
        List<String> denied = command.subList(deny + 1, command.indexOf("--append-system-prompt"));
        assertTrue(denied.containsAll(List.of("Edit", "Write", "NotebookEdit", "Bash")), denied.toString());
        assertTrue(command.contains("mcp__" + AiTool.SERVER), "the MCP tools are allowed without a prompt each");
        assertTrue(command.get(command.indexOf("--append-system-prompt") + 1)
                .startsWith("You are running inside BotMaker Studio."), "Studio's sessions are told Studio is there");

        JsonNode server = privateJson(Path.of(command.get(command.indexOf("--mcp-config") + 1)))
                .path("mcpServers").path(AiTool.SERVER);
        assertEquals("http", server.path("type").asText());
        assertEquals(URL, server.path("url").asText());
        assertEquals("Bearer " + TOKEN, server.path("headers").path("Authorization").asText());
    }

    @Test
    void aPluginSessionKeepsItsOwnEditsAndIsToldOfPluginEngine() throws IOException {
        List<String> claude = AiTool.CLAUDE_CODE.launch(Path.of("/opt/claude"), http(), false, AiTool.Work.PLUGIN)
                .command();
        List<String> denied = claude.subList(claude.indexOf("--disallowedTools") + 1,
                claude.indexOf("--append-system-prompt"));
        assertEquals(List.of("Bash"), denied, "only the shell is off, as asked");
        assertTrue(claude.get(claude.indexOf("--append-system-prompt") + 1).contains("plugin_engine"));
        assertFalse(AiTool.CLAUDE_CODE.launch(Path.of("/opt/claude"), http(), true, AiTool.Work.PLUGIN).command()
                .contains("--disallowedTools"), "nothing denied, nothing to name");

        List<String> codex = AiTool.CODEX.launch(Path.of("/opt/codex"), http(), true, AiTool.Work.PLUGIN).command();
        assertEquals("workspace-write", codex.get(codex.indexOf("--sandbox") + 1));
        JsonNode inline = JSON.readTree(AiTool.OPENCODE.launch(Path.of("/opt/opencode"), http(), false,
                AiTool.Work.PLUGIN).env().get("OPENCODE_CONFIG_CONTENT"));
        assertEquals("allow", inline.path("permission").path("edit").asText());
        JsonNode gemini = privateJson(Path.of(AiTool.GEMINI.launch(Path.of("/opt/gemini"), http(), false,
                AiTool.Work.PLUGIN).env().get("GEMINI_CLI_SYSTEM_SETTINGS_PATH")));
        assertEquals(List.of("run_shell_command"), strings(gemini.path("tools").path("exclude")));
    }

    @Test
    void claudeCodeKeepsBashWhenShellCommandsAreAllowed() throws IOException {
        List<String> command = launch(AiTool.CLAUDE_CODE, true).command();
        assertFalse(command.contains("Bash"));
        assertTrue(command.contains("Write"));
    }

    @Test
    void codexRunsReadOnlyAndReadsTheTokenFromItsEnvironment() throws IOException {
        AiTool.Launch launch = launch(AiTool.CODEX, true);
        List<String> command = launch.command();
        assertEquals("read-only", command.get(command.indexOf("--sandbox") + 1), "shell or not, it writes nothing");
        assertTrue(command.contains("mcp_servers." + AiTool.SERVER + ".url='" + URL + "'"), command.toString());
        assertTrue(command.contains("mcp_servers." + AiTool.SERVER + ".bearer_token_env_var='" + AiTool.TOKEN_ENV + "'"));
        assertEquals(TOKEN, launch.env().get(AiTool.TOKEN_ENV));
    }

    @Test
    void opencodeDeniesEditsInTheConfigItIsGiven() throws IOException {
        AiTool.Launch launch = launch(AiTool.OPENCODE, false);
        JsonNode inline = JSON.readTree(launch.env().get("OPENCODE_CONFIG_CONTENT"));
        assertEquals("deny", inline.path("permission").path("edit").asText(), "inline: above the bot's own opencode.json");
        assertEquals("deny", inline.path("permission").path("bash").asText());
        assertFalse(launch.env().get("OPENCODE_CONFIG_CONTENT").contains(TOKEN), "the environment carries no token");
        JsonNode config = privateJson(Path.of(launch.env().get("OPENCODE_CONFIG")));
        JsonNode server = config.path("mcp").path(AiTool.SERVER);
        assertEquals("remote", server.path("type").asText());
        assertEquals(URL, server.path("url").asText());

        JsonNode asking = JSON.readTree(launch(AiTool.OPENCODE, true).env().get("OPENCODE_CONFIG_CONTENT"));
        assertEquals("ask", asking.path("permission").path("bash").asText());
    }

    @Test
    void geminiExcludesItsWritingTools() throws IOException {
        AiTool.Launch launch = launch(AiTool.GEMINI, false);
        JsonNode settings = privateJson(Path.of(launch.env().get("GEMINI_CLI_SYSTEM_SETTINGS_PATH")));
        List<String> excluded = strings(settings.path("tools").path("exclude"));
        assertTrue(excluded.containsAll(List.of("write_file", "replace", "run_shell_command")), excluded.toString());
        assertEquals(URL, settings.path("mcpServers").path(AiTool.SERVER).path("httpUrl").asText());
    }

    @Test
    void claudeCodeStartsTheBridgeItselfAndStillLosesItsEditTools() throws IOException {
        List<String> command = launch(AiTool.CLAUDE_CODE, stdio(), false).command();
        assertTrue(command.containsAll(List.of("Edit", "Write", "Bash")), command.toString());
        assertFalse(command.get(command.indexOf("--append-system-prompt") + 1).contains("Studio"),
                "a session started without Studio is not told it runs inside it");
        JsonNode server = privateJson(Path.of(command.get(command.indexOf("--mcp-config") + 1)))
                .path("mcpServers").path(AiTool.SERVER);
        assertEquals("stdio", server.path("type").asText());
        assertEquals(BRIDGE.getFirst(), server.path("command").asText());
        assertEquals(BRIDGE.subList(1, BRIDGE.size()), strings(server.path("args")));
    }

    @Test
    void codexStartsTheBridgeWithTomlValuesAndNeedsNoToken() throws IOException {
        AiTool.Launch launch = launch(AiTool.CODEX, stdio(), false);
        List<String> command = launch.command();
        assertEquals("read-only", command.get(command.indexOf("--sandbox") + 1));
        String key = "mcp_servers." + AiTool.SERVER;
        assertTrue(command.contains(key + ".command='C:\\Java\\bin\\java.exe'"),
                "a TOML literal string, no double quote for Windows' command line to lose: " + command);
        assertTrue(command.contains(key + ".args=['-jar','C:\\bm\\cli.jar','mcp-bridge']"), command.toString());
        assertTrue(command.stream().noneMatch(a -> a.contains("\"")), command.toString());
        assertTrue(launch.env().isEmpty());
    }

    @Test
    void aTomlStringWithAQuoteIsABasicString() {
        assertEquals("\"it's\"", AiTool.toml("it's"));
        assertEquals("['a',\"b\\nc\"]", AiTool.toml(List.of("a", "b\nc")));
    }

    @Test
    void aToolIsNamedByItsIdOrItsExecutable() {
        assertEquals(AiTool.CLAUDE_CODE, AiTool.named("claude"));
        assertEquals(AiTool.CLAUDE_CODE, AiTool.named("claude-code"));
        assertEquals(AiTool.CODEX, AiTool.named("codex"));
        assertEquals(AiTool.UNKNOWN, AiTool.named("cursor"));
        assertEquals(AiTool.UNKNOWN, AiTool.named("unknown"), "the placeholder is not a tool");
    }

    @Test
    void opencodeStartsTheBridgeAsALocalServer() throws IOException {
        AiTool.Launch launch = launch(AiTool.OPENCODE, stdio(), false);
        JsonNode config = privateJson(Path.of(launch.env().get("OPENCODE_CONFIG")));
        assertEquals("deny", JSON.readTree(launch.env().get("OPENCODE_CONFIG_CONTENT")).path("permission").path("edit")
                .asText());
        JsonNode server = config.path("mcp").path(AiTool.SERVER);
        assertEquals("local", server.path("type").asText());
        assertEquals(BRIDGE, strings(server.path("command")));
    }

    @Test
    void geminiStartsTheBridgeAndStillExcludesItsWritingTools() throws IOException {
        AiTool.Launch launch = launch(AiTool.GEMINI, stdio(), true);
        JsonNode settings = privateJson(Path.of(launch.env().get("GEMINI_CLI_SYSTEM_SETTINGS_PATH")));
        assertEquals(List.of("write_file", "replace"), strings(settings.path("tools").path("exclude")));
        JsonNode server = settings.path("mcpServers").path(AiTool.SERVER);
        assertEquals(BRIDGE.getFirst(), server.path("command").asText());
        assertEquals(BRIDGE.subList(1, BRIDGE.size()), strings(server.path("args")));
        assertTrue(server.path("httpUrl").isMissingNode());
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aToolIsStartedByAPosixLoginShell() {
        List<String> command = List.of("/opt/claude", "--flag");
        assertEquals(List.of("/bin/zsh", "-lc", "exec \"$0\" \"$@\"", "/opt/claude", "--flag"),
                AiTool.viaLoginShell("/bin/zsh", command));
        assertEquals("/bin/bash", AiTool.viaLoginShell("/usr/bin/fish", command).getFirst(),
                "fish does not speak \"$0\" \"$@\"");
        assertEquals("/bin/bash", AiTool.viaLoginShell(null, command).getFirst());
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void locateFindsAnExecutableOnThePathAndSkipsAPlainFile() throws IOException {
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Path plain = Files.writeString(bin.resolve("codex"), "not executable");
        Path home = Files.createDirectories(dir.resolve("home"));
        assertEquals(Optional.empty(), AiTool.CODEX.locate(bin.toString(), home));

        Files.setPosixFilePermissions(plain, PosixFilePermissions.fromString("rwx------"));
        assertEquals(Optional.of(plain), AiTool.CODEX.locate("/nonexistent:" + bin, home));

        Path local = Files.createDirectories(home.resolve(".local/bin"));
        Path claude = Files.writeString(local.resolve("claude"), "#!/bin/sh\n");
        Files.setPosixFilePermissions(claude, PosixFilePermissions.fromString("rwx------"));
        assertEquals(Optional.of(claude), AiTool.CLAUDE_CODE.locate("", home),
                "a desktop-launched Studio's PATH often lacks ~/.local/bin");
    }

    @Test
    void aConnectionPrintsWithoutItsToken() {
        assertEquals("Http[http://127.0.0.1:7/mcp]",
                new AiTool.Connection.Http("http://127.0.0.1:7/mcp", "a-token", Path.of("config")).toString());
    }
}
