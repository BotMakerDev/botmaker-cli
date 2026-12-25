// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.Sha256;
import com.botmaker.cli.bmk.Central;
import com.botmaker.cli.project.PluginModules;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;

/**
 * {@link EntryFacts} and poms over GitHub's REST API, raw files and JitPack, read as data.
 *
 * <p>Anonymous, or with {@code GH_TOKEN} when the environment holds one (a workflow's read-only token, for the
 * higher rate limit). A 404 is "none"; any other failure is an {@link UncheckedIOException}, so a rate limit or an
 * outage stops the run instead of reading as "the repository is gone" and unlisting it.
 */
public final class GitHubFacts implements EntryFacts, PomFacts.Source {

    private static final String API = "https://api.github.com/repos/";
    private static final int MAX_POM_BYTES = 2 * 1024 * 1024;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final String token;
    /** Where raw files are read, with no slash at its end. */
    private final String rawRoot;
    private final Map<String, Optional<Repo>> repos = new HashMap<>();
    private final Map<String, Optional<Release>> releases = new HashMap<>();

    private GitHubFacts(String token) {
        this(token, "https://raw.githubusercontent.com");
    }

    /** Raw files read from {@code rawRoot}: a test's own server. */
    GitHubFacts(String token, String rawRoot) {
        this.token = token == null || token.isBlank() ? null : token.trim();
        this.rawRoot = rawRoot;
    }

    /** With {@code GH_TOKEN} when it is set. */
    public static GitHubFacts anonymousOrToken() {
        return new GitHubFacts(System.getenv("GH_TOKEN"));
    }

    /** With a host's own sign-in, Studio's: anonymous when {@code token} is blank. */
    public static GitHubFacts withToken(String token) {
        return new GitHubFacts(token);
    }

    @Override
    public Optional<Repo> repo(String repo) {
        return repos.computeIfAbsent(repo, r -> api(API + r).map(json -> new Repo(
                json.path("owner").path("id").asLong(), json.path("owner").path("login").asText(),
                json.path("name").asText(), json.path("description").asText(""),
                StreamSupport.stream(json.path("topics").spliterator(), false).map(JsonNode::asText).toList(),
                json.path("stargazers_count").asInt(),
                Optional.ofNullable(json.path("parent").path("full_name").textValue()), json.path("id").asLong())));
    }

    @Override
    public Optional<Release> release(String repo, String tag) {
        // Only a published release is kept: one its CI is still making is asked again later, and a cached "none"
        // or draft would answer every later ask.
        Optional<Release> known = releases.get(repo + "@" + tag);
        if (known != null) return known;
        Optional<Release> found = api(API + repo + "/releases/tags/" + encode(tag))
                .map(json -> new Release(json.path("author").path("login").asText(),
                        json.path("draft").asBoolean(), json.path("prerelease").asBoolean(),
                        json.path("published_at").textValue(), assetDownloads(json.path("assets"))));
        found.filter(release -> !release.draft()).ifPresent(release -> releases.put(repo + "@" + tag, found));
        return found;
    }

    /** Each asset's {@code download_count} by its name; a name listed twice keeps its first count. */
    private static Map<String, Integer> assetDownloads(JsonNode assets) {
        Map<String, Integer> counts = new HashMap<>();
        for (JsonNode asset : assets) {
            counts.putIfAbsent(asset.path("name").asText(), asset.path("download_count").asInt());
        }
        return counts;
    }

    @Override
    public boolean jitpackServes(String coordinate, String tag) {
        try {
            // JitPack builds a tag the first time it is asked for, which can take minutes.
            return get(jitpackUrl(coordinate, tag, Artifact.POM), Duration.ofMinutes(10), false).statusCode() == 200;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public Optional<String> tagCommit(String repo, String tag) {
        Optional<JsonNode> object = api(API + repo + "/git/ref/tags/" + encode(tag)).map(json -> json.path("object"));
        // An annotated tag is a tag object naming the commit (or, rarely, another tag): peeled a few levels.
        for (int depth = 0; depth < 4 && object.isPresent(); depth++) {
            String type = object.get().path("type").asText();
            String sha = object.get().path("sha").asText();
            if (type.equals("commit")) return ApprovedRelease.COMMIT.matcher(sha).matches() ? Optional.of(sha) : Optional.empty();
            if (!type.equals("tag")) return Optional.empty();
            object = api(API + repo + "/git/tags/" + sha).map(json -> json.path("object"));
        }
        return Optional.empty();
    }

    @Override
    public Optional<String> jitpackSha256(String coordinate, String tag, Artifact artifact) {
        try {
            return sha256Of(jitpackUrl(coordinate, tag, artifact));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    @Override
    public Central central() {
        return Central.maven();
    }

    @Override
    public Central google() {
        return Central.google();
    }

    /** Downloaded from the release's own link and hashed; a failure other than a 404 stops the run. */
    @Override
    public Optional<String> releaseAssetSha256(String repo, String tag, String name) {
        Optional<String> url = api(API + repo + "/releases/tags/" + encode(tag)).flatMap(json ->
                StreamSupport.stream(json.path("assets").spliterator(), false)
                        .filter(asset -> name.equals(asset.path("name").asText()))
                        .map(asset -> asset.path("browser_download_url").asText()).findFirst());
        if (url.isEmpty()) return Optional.empty();
        try {
            return sha256Of(url.get());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The sha256 of what {@code url} serves, streamed; empty on a 404. */
    private Optional<String> sha256Of(String url) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)).GET().build();
        try {
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() == 404) return Optional.empty();
                if (response.statusCode() != 200) throw new IOException(url + " answered " + response.statusCode());
                return Optional.of(Sha256.of(body));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while fetching " + url, e);
        }
    }

    /** {@code coordinate}'s {@code artifact} at {@code tag} on JitPack. */
    private static String jitpackUrl(String coordinate, String tag, Artifact artifact) {
        int colon = coordinate.indexOf(':');
        String group = coordinate.substring(0, colon).replace('.', '/');
        String name = coordinate.substring(colon + 1);
        String version = encode(tag);
        return "https://jitpack.io/" + group + "/" + name + "/" + version + "/" + name + "-" + version + "."
                + artifact.extension();
    }

    @Override
    public Optional<String> pom(String repo, String tag) {
        return raw(repo, tag, "pom.xml");
    }

    @Override
    public Optional<PluginModules.Found> pluginModule(String repo, String ref) {
        try {
            return PluginModules.find(module -> module.isEmpty()
                    ? pom(repo, ref) : raw(repo, ref, module + "/pom.xml"));
        } catch (IOException unparsed) {
            // A pom that does not parse, the same at every ask. One GitHub did not serve is unchecked, and goes on.
            return Optional.empty();
        }
    }

    /**
     * One file of {@code repo} at {@code ref}; empty when it is absent, or over 2 MB: that is its author's doing, and
     * thrown it would stop the index for every other entry.
     *
     * @throws UncheckedIOException when GitHub did not answer, so that no caller takes that for "no such file"
     */
    public Optional<String> raw(String repo, String ref, String path) {
        return file(repo, ref, path).found();
    }

    /**
     * {@link #raw}, telling a file over 2 MB from one that is absent.
     *
     * @throws UncheckedIOException when GitHub did not answer
     */
    public Fetched<String> file(String repo, String ref, String path) {
        String url = rawRoot + "/" + repo + "/" + encode(ref) + "/" + path;
        try {
            HttpResponse<InputStream> response = get(url, Duration.ofSeconds(30), false,
                    HttpResponse.BodyHandlers.ofInputStream());
            byte[] read;
            // One byte past the limit is enough to refuse it; closing the stream ends the download there.
            try (InputStream body = response.body()) {
                if (response.statusCode() == 404) return new Fetched.Absent<>();
                if (response.statusCode() != 200) {
                    throw new IOException("GitHub answered " + response.statusCode() + " for " + url);
                }
                read = body.readNBytes(MAX_POM_BYTES + 1);
            }
            if (read.length > MAX_POM_BYTES) {
                return new Fetched.Unreadable<>(path + " is over 2 MB, more than this version of BotMaker reads");
            }
            return new Fetched.Found<>(new String(read, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The names of the files in folder {@code dir} of {@code repo} at {@code ref}: empty list when the folder does
     * not exist, empty when GitHub did not answer.
     */
    public Optional<List<String>> names(String repo, String ref, String dir) {
        try {
            String folder = dir.endsWith("/") ? dir.substring(0, dir.length() - 1) : dir;
            return Optional.of(api("https://api.github.com/repos/" + repo + "/contents/" + folder + "?ref="
                    + encode(ref)).map(node -> {
                List<String> names = new ArrayList<>();
                node.forEach(item -> {
                    if ("file".equals(item.path("type").asText())) names.add(item.path("name").asText());
                });
                return names;
            }).orElse(List.of()));
        } catch (UncheckedIOException e) {
            return Optional.empty();
        }
    }

    private Optional<JsonNode> api(String url) {
        try {
            HttpResponse<byte[]> response = get(url, Duration.ofSeconds(30), true);
            if (response.statusCode() == 404) return Optional.empty();
            if (response.statusCode() / 100 != 2) {
                throw new IOException("GitHub answered " + response.statusCode() + " for " + url);
            }
            return Optional.of(CatalogJson.lenient().readTree(response.body()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private HttpResponse<byte[]> get(String url, Duration timeout, boolean api) throws IOException {
        return get(url, timeout, api, HttpResponse.BodyHandlers.ofByteArray());
    }

    private <T> HttpResponse<T> get(String url, Duration timeout, boolean api, HttpResponse.BodyHandler<T> body)
            throws IOException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET();
        if (api) {
            request.header("Accept", "application/vnd.github+json");
            if (token != null) request.header("Authorization", "Bearer " + token);
        }
        try {
            return http.send(request.build(), body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while fetching " + url, e);
        }
    }

    private static String encode(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8);
    }
}
