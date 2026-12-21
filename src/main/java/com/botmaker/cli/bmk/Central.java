// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.bmk;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether Maven Central serves a jar, byte for byte: what decides that a {@code .bmk} lists it rather than packs it
 * (2026-10-25). The groupId says nothing: {@code com.github.jai-imageio} is a Central jar, and JitPack builds any
 * {@code com.github.*} repository. A jar Central serves with the same bytes is fetched from Central on first open;
 * every other is packed in {@code lib/}.
 *
 * <p>The same question is asked of Google's Maven ({@link #google()}, 2026-12-14), whose Android jars Central lacks
 * ({@code apksig}): such a jar is still packed, and the catalog accepts it when Google serves those bytes.
 */
@FunctionalInterface
public interface Central {

    String REPOSITORY = "https://repo1.maven.org/maven2/";

    /** Google's Maven, as the SDK's pom declares it. */
    String GOOGLE = "https://dl.google.com/dl/android/maven2/";

    /** Whether the repository serves {@code lib}'s coordinate as exactly {@code bytes}. */
    boolean serves(BotJson.Lib lib, byte[] bytes) throws IOException;

    /**
     * Central over HTTP, each coordinate asked once by this instance: its {@code .jar.sha256}, else its {@code .sha1}.
     * Neither file means Central has no such jar. Central not answering refuses: a guess would pack a jar the
     * catalog's rebuild lists, and the two files would differ.
     */
    static Central maven() {
        return at(REPOSITORY, "Maven Central");
    }

    /** Google's Maven over HTTP, asked as {@link #maven()} asks Central. */
    static Central google() {
        return at(GOOGLE, "Google's Maven");
    }

    /**
     * {@code repository} over HTTP, called {@code name} in a refusal, asked as {@link #maven()} asks Central: a 429 or
     * 503 is asked again {@link #RETRIES} times, after the wait it names.
     */
    static Central at(String repository, String name) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        Map<String, Optional<String[]>> asked = new ConcurrentHashMap<>();
        return (lib, bytes) -> {
            Optional<String[]> sums = asked.get(lib.coordinate());
            if (sums == null) {
                sums = sums(http, jarUrl(repository, lib), name);
                asked.put(lib.coordinate(), sums);
            }
            return sums.map(s -> matches(s, bytes)).orElse(false);
        };
    }

    /** {@code lib}'s jar on Central. */
    static String jarUrl(BotJson.Lib lib) {
        return jarUrl(REPOSITORY, lib);
    }

    /** {@code lib}'s jar in {@code repository}. */
    static String jarUrl(String repository, BotJson.Lib lib) {
        return repository + lib.groupId().replace('.', '/') + "/" + lib.artifactId() + "/" + lib.version() + "/"
                + lib.artifactId() + "-" + lib.version() + lib.classifier().map(c -> "-" + c).orElse("") + ".jar";
    }

    /** Whether {@code bytes} have the checksum the repository gave: {@code {"sha256", hex}} or {@code {"sha1", hex}}. */
    static boolean matches(String[] sum, byte[] bytes) {
        String algorithm = sum[0].equals("sha256") ? "SHA-256" : "SHA-1";
        try {
            String hex = HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(bytes));
            return hex.equals(sum[1]);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every JDK has " + algorithm, e);
        }
    }

    private static Optional<String[]> sums(HttpClient http, String jar, String name) throws IOException {
        for (String kind : new String[] {"sha256", "sha1"}) {
            Optional<String> hex = checksum(http, jar + "." + kind, name);
            if (hex.isPresent()) return Optional.of(new String[] {kind, hex.get()});
        }
        return Optional.empty();
    }

    /** The checksum file's hex, empty when the repository has none (404). */
    private static Optional<String> checksum(HttpClient http, String url, String name) throws IOException {
        HttpResponse<String> got;
        try {
            got = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            // Central throttles bursts (429) and sheds load (503): asked again after the wait it names, it answers.
            for (int retry = 1; retry <= RETRIES && busy(got.statusCode()); retry++) {
                Thread.sleep(wait(got.headers().firstValue("Retry-After"), retry).toMillis());
                got = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET()
                        .build(), HttpResponse.BodyHandlers.ofString());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BotFile.Refused("stopped while asking " + name + " about " + url + ".");
        } catch (IOException e) {
            throw new BotFile.Refused("could not reach " + name + " (" + e.getMessage() + "): a .bmk lists only the "
                    + "jars Central serves, and the catalog checks the jars it packs, so it needs to ask.");
        }
        if (got.statusCode() == 404) return Optional.empty();
        if (got.statusCode() != 200) {
            throw new BotFile.Refused(name + " answered " + got.statusCode() + " for " + url + "; try again.");
        }
        // The file is the hex, sometimes followed by the jar's name.
        // Anything but a checksum (a proxy's page) refuses: read as one, it would pack a jar the rebuild lists.
        String hex = got.body().strip().split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (!hex.matches("[0-9a-f]{40}|[0-9a-f]{64}")) {
            throw new BotFile.Refused(url + " is not a checksum; is something between you and " + name + "?");
        }
        return Optional.of(hex);
    }

    /** How many times a busy answer is asked again before it refuses. */
    int RETRIES = 3;

    private static boolean busy(int status) {
        return status == 429 || status == 503;
    }

    /**
     * The wait before {@code retry} (from 1): the seconds a {@code Retry-After} names, at most 30, else 2, 4, 8 s.
     * A date form or anything unreadable counts as none.
     */
    static Duration wait(Optional<String> retryAfter, int retry) {
        Duration doubling = Duration.ofSeconds(1L << retry);
        return retryAfter.filter(v -> v.strip().matches("\\d{1,9}"))
                .map(v -> Duration.ofSeconds(Math.min(30, Long.parseLong(v.strip()))))
                .orElse(doubling);
    }
}
