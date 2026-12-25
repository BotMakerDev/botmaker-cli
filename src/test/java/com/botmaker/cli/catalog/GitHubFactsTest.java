// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.publish.CatalogPr;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link GitHubFacts}' raw files, from a server of the test's: 404 is "none", any other failure is no answer. */
class GitHubFactsTest {

    private static final String REPO = "somedev/thing";
    private static final String ROOT = "/" + REPO + "/v1/";

    private record Answer(int status, byte[] body) {
        Answer(int status, String body) {
            this(status, body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private final Map<String, Answer> answers = new ConcurrentHashMap<>();
    private HttpServer server;
    private GitHubFacts facts;

    @BeforeEach
    void serve() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            Answer answer = answers.getOrDefault(exchange.getRequestURI().getPath(), new Answer(404, "none"));
            exchange.sendResponseHeaders(answer.status(), answer.body().length);
            exchange.getResponseBody().write(answer.body());
            exchange.close();
        });
        server.start();
        facts = new GitHubFacts(null, "http://" + server.getAddress().getHostString() + ":"
                + server.getAddress().getPort());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void onlyA404IsNoFile() {
        answers.put(ROOT + "pom.xml", new Answer(200, "<project/>"));
        assertEquals(Optional.of("<project/>"), facts.pom(REPO, "v1"));
        assertEquals(Optional.empty(), facts.raw(REPO, "v1", "other.xml"));

        for (int status : new int[]{429, 500, 503}) {
            answers.put(ROOT + "pom.xml", new Answer(status, "later"));
            UncheckedIOException none = assertThrows(UncheckedIOException.class, () -> facts.pom(REPO, "v1"));
            assertTrue(none.getCause().getMessage().contains(String.valueOf(status)), none.getMessage());
        }
        server.stop(0);
        assertThrows(UncheckedIOException.class, () -> facts.pom(REPO, "v1"));
    }

    /** Its author's doing, the same at every ask: thrown, it would stop the index for every other entry. */
    @Test
    void aFileOverTheLimitIsNone() {
        answers.put(ROOT + "pom.xml", new Answer(200, new byte[2 * 1024 * 1024 + 1]));
        assertEquals(Optional.empty(), facts.pom(REPO, "v1"));
    }

    /** The rest of a file over the limit is not downloaded: one that never ends would fill the memory. */
    @Test
    void aFileOverTheLimitIsReadNoFurther() throws Exception {
        long all = 64L * 1024 * 1024;
        CompletableFuture<Long> sent = new CompletableFuture<>();
        server.createContext(ROOT + "pom.xml", exchange -> {
            long count = 0;
            try {
                exchange.sendResponseHeaders(200, 0);
                byte[] block = new byte[64 * 1024];
                for (; count < all; count += block.length) exchange.getResponseBody().write(block);
            } catch (IOException closed) {
                // The reader is gone.
            } finally {
                sent.complete(count);
                exchange.close();
            }
        });
        assertEquals(Optional.empty(), facts.pom(REPO, "v1"));
        assertTrue(sent.get(30, TimeUnit.SECONDS) < all, "sent whole");
    }

    @Test
    void aModuleGitHubDidNotServeIsNotNoModule() {
        answers.put(ROOT + "pom.xml", new Answer(200, "<project><artifactId>repo</artifactId><modules>"
                + "<module>thing-plugin</module></modules></project>"));
        answers.put(ROOT + "thing-plugin/pom.xml", new Answer(500, "later"));
        assertThrows(UncheckedIOException.class, () -> facts.pluginModule(REPO, "v1"));

        answers.put(ROOT + "thing-plugin/pom.xml", new Answer(200, "<project><artifactId>thing-plugin</artifactId>"
                + "<properties><botmaker.plugin>a.Thing</botmaker.plugin></properties></project>"));
        assertEquals("thing-plugin", facts.pluginModule(REPO, "v1").orElseThrow().module());

        answers.put(ROOT + "thing-plugin/pom.xml", new Answer(200, "<project"));
        assertEquals(Optional.empty(), facts.pluginModule(REPO, "v1"), "a pom that does not parse is the author's");
    }

    /** An entry not served must not read as "not listed": a publish would write a new one over its releases. */
    @Test
    void anEntryGitHubDidNotServeIsNotUnlisted() {
        EntryPath path = EntryPath.parse(EntryPath.plugin(REPO)).orElseThrow();
        CatalogPr.Reader catalog = CatalogPr.Reader.of(facts);
        assertEquals(new Fetched.Absent<>(), catalog.listed(path));
        answers.put("/" + CatalogPr.REPO + "/main/" + path.path(), new Answer(500, "later"));
        assertThrows(UncheckedIOException.class, () -> catalog.listed(path));
    }

    /** Nor one this version cannot read, nor an index over the limit: each says why. */
    @Test
    void aCatalogFileThatCannotBeReadIsNotAbsent() {
        EntryPath path = EntryPath.parse(EntryPath.plugin(REPO)).orElseThrow();
        CatalogPr.Reader catalog = CatalogPr.Reader.of(facts);
        String entry = "/" + CatalogPr.REPO + "/main/" + path.path();
        String index = "/" + CatalogPr.REPO + "/main/" + Catalog.FILE;
        for (String text : List.of("{\"repo\":\"" + REPO + "\",\"releases\":[],\"newer\":1}", "{\"repo\":", "null", "")) {
            answers.put(entry, new Answer(200, text));
            assertTrue(why(catalog.listed(path)).startsWith(path.path() + " cannot be read"), text);
        }
        answers.put(entry, new Answer(200, FakeFacts.pluginJson(REPO, "v1")));
        assertEquals(REPO, catalog.listed(path).found().orElseThrow().repo());

        assertEquals(new Fetched.Absent<>(), catalog.catalog());
        answers.put(index, new Answer(200, "<html>"));
        assertTrue(why(catalog.catalog()).startsWith(Catalog.FILE + " cannot be read"));
        answers.put(index, new Answer(200, new byte[2 * 1024 * 1024 + 1]));
        assertTrue(why(catalog.catalog()).contains("over 2 MB"));
    }

    private static String why(Fetched<?> file) {
        return assertInstanceOf(Fetched.Unreadable.class, file).why();
    }
}
