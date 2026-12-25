// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * {@code bots/<owner>__<repo>.json}.
 *
 * @param releases     each with the commit Studio installs
 * @param detached     the bot is a fork that stopped following its original (Studio's <i>Stop following</i>):
 *                     {@code catalog.json} then names no {@code forkOf}. Omitted from the file when false.
 * @param formerly     {@link Entry#formerly()}; omitted from the file when empty
 * @param repositoryId {@link Entry#repositoryId()}; omitted from the file when unknown
 * @param ownerId      {@link Entry#ownerId()}; omitted from the file when unknown
 */
@JsonPropertyOrder({"repo", "repositoryId", "ownerId", "releases", "detached", "formerly"})
public record BotEntry(String repo, List<ApprovedRelease> releases,
                       @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean detached,
                       @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> formerly,
                       @JsonInclude(JsonInclude.Include.NON_DEFAULT) long repositoryId,
                       @JsonInclude(JsonInclude.Include.NON_DEFAULT) long ownerId) implements Entry {

    public BotEntry {
        Entry.required(repo, "repo");
        releases = Entry.releases(releases, false);
        formerly = Entry.formerly(formerly, repo);
        Entry.ids(repositoryId, ownerId);
    }

    /** A bot never moved, its repository's ids not known. */
    public BotEntry(String repo, List<ApprovedRelease> releases, boolean detached) {
        this(repo, releases, detached, List.of(), 0, 0);
    }

    @Override
    public BotEntry withReleases(List<ApprovedRelease> releases) {
        return new BotEntry(repo, releases, detached, formerly, repositoryId, ownerId);
    }

    /** The same entry, following its original or not. */
    public BotEntry withDetached(boolean detached) {
        return new BotEntry(repo, releases, detached, formerly, repositoryId, ownerId);
    }

    @Override
    public BotEntry identified(EntryFacts.Repo repo) {
        return repo.id() == 0 ? this
                : new BotEntry(this.repo, releases, detached, formerly, repo.id(), repo.ownerId());
    }

    @Override
    public BotEntry moved(String slug, long ownerId) {
        return new BotEntry(slug, releases, detached, formerlyAnd(repo, slug), repositoryId,
                repositoryId == 0 ? 0 : ownerId);
    }

    public static BotEntry read(Path file) throws IOException {
        return CatalogJson.strict().readValue(Files.readString(file), BotEntry.class);
    }
}
