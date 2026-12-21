// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.bmk;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A repository that throttles is asked again after the wait it names; one that stays busy refuses. */
class CentralTest {

    private static final byte[] JAR = {1, 2, 3};
    private static final BotJson.Lib LIB = new BotJson.Lib(null, "org.example:lib:1.0", null);

    private HttpServer server;
    private final AtomicInteger asked = new AtomicInteger();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** Answers {@code busy} times 429 (Retry-After 0), then the jar's sha256. */
    private Central throttling(int busy) throws Exception {
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JAR));
        server.createContext("/", exchange -> {
            boolean throttled = asked.incrementAndGet() <= busy;
            byte[] body = (throttled ? "slow down" : sha).getBytes(StandardCharsets.UTF_8);
            if (throttled) exchange.getResponseHeaders().add("Retry-After", "0");
            exchange.sendResponseHeaders(throttled ? 429 : 200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        return Central.at("http://127.0.0.1:" + server.getAddress().getPort() + "/", "the test repository");
    }

    @Test
    void asksAgainAfterAThrottle() throws Exception {
        assertTrue(throttling(2).serves(LIB, JAR));
        assertEquals(3, asked.get());
    }

    @Test
    void refusesWhenItStaysBusy() throws Exception {
        Central central = throttling(Central.RETRIES + 1);
        BotFile.Refused refused = assertThrows(BotFile.Refused.class, () -> central.serves(LIB, JAR));
        assertTrue(refused.getMessage().startsWith("the test repository answered 429"), refused.getMessage());
        assertEquals(Central.RETRIES + 1, asked.get());
    }

    @Test
    void waitsWhatRetryAfterNamesElseDoubles() {
        assertEquals(Duration.ofSeconds(5), Central.wait(Optional.of(" 5 "), 1));
        assertEquals(Duration.ofSeconds(30), Central.wait(Optional.of("600"), 1));
        assertEquals(Duration.ofSeconds(4), Central.wait(Optional.of("Wed, 21 Oct 2026 07:28:00 GMT"), 2));
        assertEquals(Duration.ofSeconds(8), Central.wait(Optional.empty(), 3));
    }
}
