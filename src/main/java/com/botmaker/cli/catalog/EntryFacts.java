// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.bmk.Central;
import com.botmaker.cli.project.PluginModules;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What GitHub and JitPack say about an entry's repository, read as data. An interface so the check and the
 * builder are tested without the network.
 */
public interface EntryFacts {

    /**
     * A GitHub Release. {@code authorLogin} made it, which needs push access to the repository.
     *
     * @param publishedAt    when it was published (ISO-8601), {@code null} for a draft
     * @param assetDownloads each attached file's GitHub {@code download_count}, by file name (2026-11-21)
     */
    record Release(String authorLogin, boolean draft, boolean prerelease, String publishedAt,
                   Map<String, Integer> assetDownloads) {

        public Release {
            assetDownloads = assetDownloads == null ? Map.of() : Map.copyOf(assetDownloads);
        }

        /** A release with no time and no files. */
        public Release(String authorLogin, boolean draft, boolean prerelease) {
            this(authorLogin, draft, prerelease, null, Map.of());
        }

        /** How often its {@code .bmk} was downloaded, or {@code null} when it has none. */
        public Integer bmkDownloads() {
            return assetDownloads.entrySet().stream().filter(e -> e.getKey().endsWith(".bmk"))
                    .map(Map.Entry::getValue).reduce(Integer::sum).orElse(null);
        }
    }

    /**
     * A repository as GitHub describes it now (after a rename or a transfer).
     *
     * @param name   its current name, which a rename changes while the entry still says the old one
     * @param parent the repository it was forked from, {@code owner/name}
     * @param id     GitHub's number for the repository, which a rename and a transfer keep (2026-11-21); {@code 0}
     *               when unknown, which matches nothing
     */
    record Repo(long ownerId, String ownerLogin, String name, String description, List<String> topics, int stars,
                Optional<String> parent, long id) {

        /** A repository whose id is not known. */
        public Repo(long ownerId, String ownerLogin, String name, String description, List<String> topics, int stars,
                    Optional<String> parent) {
            this(ownerId, ownerLogin, name, description, topics, stars, parent, 0);
        }

        /** What JitPack serves it as now: {@code com.github.<owner>:<name>}. */
        public String coordinate() {
            return "com.github." + ownerLogin + ":" + name;
        }

        /** {@code owner/name} as GitHub names it now. */
        public String slug() {
            return ownerLogin + "/" + name;
        }

        /** Whether {@code other} is this very repository by its id, whatever its slug. */
        public boolean sameAs(Repo other) {
            return id != 0 && id == other.id;
        }

        public Repo {
            topics = topics == null ? List.of() : List.copyOf(topics);
            description = description == null ? "" : description;
        }
    }

    /** The release at {@code tag}, or empty when there is none. */
    Optional<Release> release(String repo, String tag);

    /** The repository, or empty when it is gone or private. */
    Optional<Repo> repo(String repo);

    /**
     * Which folder of {@code repo} at {@code ref} (a tag or a commit) is its plugin, read off its poms
     * ({@link PluginModules}); empty when its root pom is the plugin, or nothing says.
     */
    default Optional<PluginModules.Found> pluginModule(String repo, String ref) {
        return Optional.empty();
    }

    /**
     * JitPack's coordinate (no version) for the plugin of {@code repo} at {@code ref}: its module's,
     * {@code com.github.<owner>.<repo>:<artifactId>}, else the repository's own ({@link Repo#coordinate()}).
     */
    default String pluginCoordinate(Repo repo, String ref) {
        return pluginModule(repo.slug(), ref).filter(f -> !f.root())
                .map(f -> f.coordinate(repo.ownerLogin(), repo.name())).orElse(repo.coordinate());
    }

    /** Whether JitPack serves {@code coordinate} (no version) at {@code tag}. */
    boolean jitpackServes(String coordinate, String tag);

    /**
     * The sha256 (lower-case hex) of the file {@code name} attached to {@code repo}'s GitHub Release at {@code tag},
     * as GitHub serves it now; empty when there is no such release or file. A bot's {@code .bmk} (2026-10-25).
     */
    Optional<String> releaseAssetSha256(String repo, String tag, String name);

    /** The commit {@code tag} points at now (an annotated tag peeled), or empty when there is no such tag. */
    Optional<String> tagCommit(String repo, String tag);

    /** The two files of a plugin release a host downloads, and what {@link ApprovedRelease} pins. */
    enum Artifact {
        JAR("jar"), POM("pom");

        private final String extension;

        Artifact(String extension) {
            this.extension = extension;
        }

        public String extension() {
            return extension;
        }
    }

    /**
     * The sha256 (lower-case hex) of {@code coordinate}'s {@code artifact} at {@code tag} as JitPack serves it now,
     * or empty when it serves none.
     */
    Optional<String> jitpackSha256(String coordinate, String tag, Artifact artifact);

    /** Maven Central, which decides the jars a bot's {@code .bmk} lists rather than packs; one per check. */
    Central central();

    /**
     * Google's Maven, the only source of some Android jars a bot's SDK brings ({@code apksig}): a jar a {@code .bmk}
     * packs passes when Google serves it byte for byte, as when JitPack does.
     */
    Central google();
}
