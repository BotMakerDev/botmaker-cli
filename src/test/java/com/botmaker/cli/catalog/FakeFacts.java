// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.bmk.Central;
import com.botmaker.cli.project.PluginModules;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import java.io.UncheckedIOException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link EntryFacts} and poms from maps the test fills. A release's tag points at {@link #commitOf}{@code (tag)} and
 * JitPack serves {@link #shaOf}{@code ("jar:" + tag)} unless the test says otherwise, which is what
 * {@link #botRelease} and {@link #pluginRelease} pin.
 */
public final class FakeFacts implements EntryFacts, PomFacts.Source {

    final Map<String, Repo> repos = new HashMap<>();
    public final Map<String, Release> releases = new HashMap<>();
    public final Map<String, String> commits = new HashMap<>();
    public final Set<String> jitpack = new HashSet<>();
    final Map<String, String> hashes = new HashMap<>();
    final Map<String, String> poms = new HashMap<>();
    /** The coordinates Maven Central serves, each as the very bytes asked about. */
    public final Set<String> central = new HashSet<>();

    @Override
    public Central central() {
        return (lib, bytes) -> central.contains(lib.coordinate());
    }

    /** The coordinates Google's Maven serves, each as the very bytes asked about. */
    public final Set<String> google = new HashSet<>();

    @Override
    public Central google() {
        return (lib, bytes) -> google.contains(lib.coordinate());
    }

    /** The pom of {@code slug} at {@code tag}'s commit. */
    FakeFacts pom(String slug, String tag, String xml) {
        poms.put(slug + "@" + commitOf(tag), xml);
        return this;
    }

    /** A pom at a ref read as written, a tag rather than a release's commit: the plugin parent a pom names. */
    FakeFacts pomAtRef(String slug, String ref, String xml) {
        poms.put(slug + "@" + ref, xml);
        return this;
    }

    /** The files GitHub does not answer for, keyed as {@link #poms} is. */
    private final Set<String> failing = new HashSet<>();

    /** GitHub does not answer for {@code path} of {@code slug} at {@code tag}'s commit, {@code ""} the root pom. */
    FakeFacts failing(String slug, String tag, String path) {
        failing.add(slug + "@" + commitOf(tag) + (path.isEmpty() ? "" : "/" + path));
        return this;
    }

    private Optional<String> answered(String key) {
        if (failing.contains(key)) throw new UncheckedIOException(new IOException(key + " answered 500"));
        return Optional.ofNullable(poms.get(key));
    }

    @Override
    public Optional<String> pom(String repo, String ref) {
        return answered(repo + "@" + ref);
    }

    /** Another file of {@code slug} at {@code tag}'s commit, a module's pom ({@code sdk-plugin/pom.xml}). */
    FakeFacts file(String slug, String tag, String path, String text) {
        poms.put(slug + "@" + commitOf(tag) + "/" + path, text);
        return this;
    }

    @Override
    public Optional<String> raw(String repo, String ref, String path) {
        return answered(repo + "@" + ref + "/" + path);
    }

    @Override
    public Optional<PluginModules.Found> pluginModule(String repo, String ref) {
        try {
            return PluginModules.find(module -> module.isEmpty()
                    ? pom(repo, ref) : raw(repo, ref, module + "/pom.xml"));
        } catch (IOException unreadable) {
            return Optional.empty();
        }
    }

    public FakeFacts repo(String slug, long ownerId, String description, String parent) {
        return repo(slug, ownerId, slug, description, parent);
    }

    /** {@code slug} as the entry names it, described by GitHub as {@code now} (after a rename or a transfer). */
    FakeFacts repo(String slug, long ownerId, String now, String description, String parent) {
        int slash = now.indexOf('/');
        repos.put(slug, new Repo(ownerId, now.substring(0, slash), now.substring(slash + 1), description,
                List.of("idle"), 3, Optional.ofNullable(parent), idOf(now)));
        return this;
    }

    /** One id per repository as GitHub names it now, so an old slug and its new one share it. */
    static long idOf(String now) {
        return Math.abs((long) now.toLowerCase(Locale.ROOT).hashCode()) + 1;
    }

    /** {@code slug} described as {@code now} with GitHub's id {@code id}: another repository holding a slug. */
    FakeFacts repoWithId(String slug, String now, long id) {
        int slash = now.indexOf('/');
        repos.put(slug, new Repo(1, now.substring(0, slash), now.substring(slash + 1), "", List.of(), 0,
                Optional.empty(), id));
        return this;
    }

    /** A published release made by {@code author}, its tag at {@link #commitOf}{@code (tag)}. */
    public FakeFacts release(String slug, String tag, String author) {
        releases.put(slug + "@" + tag, new Release(author, false, false));
        commits.put(slug + "@" + tag, commitOf(tag));
        return this;
    }

    @Override
    public Optional<Release> release(String repo, String tag) {
        return Optional.ofNullable(releases.get(repo + "@" + tag));
    }

    @Override
    public Optional<Repo> repo(String repo) {
        return Optional.ofNullable(repos.get(repo));
    }

    @Override
    public boolean jitpackServes(String coordinate, String tag) {
        return jitpack.contains(coordinate + ":" + tag);
    }

    /** The sha256 of each release file, keyed {@code repo@tag/name}. */
    public final Map<String, String> assets = new HashMap<>();

    @Override
    public Optional<String> releaseAssetSha256(String repo, String tag, String name) {
        return Optional.ofNullable(assets.get(repo + "@" + tag + "/" + name));
    }

    @Override
    public Optional<String> tagCommit(String repo, String tag) {
        return Optional.ofNullable(commits.get(repo + "@" + tag));
    }

    @Override
    public Optional<String> jitpackSha256(String coordinate, String tag, Artifact artifact) {
        if (!jitpackServes(coordinate, tag)) return Optional.empty();
        String key = artifact.extension() + ":" + tag;
        return Optional.of(hashes.getOrDefault(coordinate + ":" + key, shaOf(key)));
    }

    /** A commit hash for {@code tag}: 40 hex digits. */
    public static String commitOf(String tag) {
        return shaOf("commit:" + tag).substring(0, 40);
    }

    static String shaOf(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static ApprovedRelease botRelease(String tag) {
        return ApprovedRelease.ofBot(tag, commitOf(tag));
    }

    public static ApprovedRelease pluginRelease(String tag) {
        return new ApprovedRelease(tag, commitOf(tag), shaOf("jar:" + tag), shaOf("pom:" + tag));
    }

    /** A bot entry's file text, its releases pinned as {@link #botRelease}. */
    static String botJson(String repo, String... tags) {
        return json(new BotEntry(repo, Arrays.stream(tags).map(FakeFacts::botRelease).toList(), false));
    }

    /** A plugin entry's file text, its releases pinned as {@link #pluginRelease}. */
    static String pluginJson(String repo, String... tags) {
        return json(new PluginEntry(repo,Arrays.stream(tags).map(FakeFacts::pluginRelease).toList()));
    }

    /** An entry or a release as the entry file writes it. */
    static String json(Object value) {
        try {
            return CatalogJson.strict().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
