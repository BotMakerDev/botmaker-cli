// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.project;

import com.botmaker.plugin.host.PluginPoms;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Which folder of a repository is its plugin: the root, when its pom sets {@code botmaker.plugin}, else the one module
 * of the root aggregator whose pom does. A library and its plugin are two modules of one repository (the SDK's
 * {@code sdk} and {@code sdk-plugin}, 2026-12-19), and JitPack serves such a module as
 * {@code com.github.<owner>.<repo>:<artifactId>}, so the catalog, {@code plugin validate} and {@code plugin publish}
 * all ask here first.
 *
 * <p>Read as data, like {@link Poms}: no build, no code of the repository's.
 */
public final class PluginModules {

    /** The most modules a repository's pom may list for its plugin to be looked for among them. */
    static final int MAX_MODULES = 32;
    /** A module's folder or artifactId: one path segment of Maven's name characters, never {@code .} or {@code ..}. */
    private static final Pattern NAME = Pattern.compile("(?!\\.{1,2}$)[A-Za-z0-9_.-]+");

    private PluginModules() {
    }

    /** A pom's text by its folder below the root ({@code ""} the root itself); empty when there is none. */
    @FunctionalInterface
    public interface Texts {
        Optional<String> pom(String module) throws IOException;
    }

    /**
     * The plugin's folder and artifactId.
     *
     * @param module     its folder below the root, {@code ""} for the root
     * @param artifactId its pom's own artifactId
     */
    public record Found(String module, String artifactId) {

        /** Whether the plugin is the repository's root pom, which JitPack serves under the repository's name. */
        public boolean root() {
            return module.isEmpty();
        }

        /** JitPack's coordinate for it in {@code owner/repo}, no version. */
        public String coordinate(String owner, String repo) {
            return root() ? "com.github." + owner + ":" + repo : "com.github." + owner + "." + repo + ":" + artifactId;
        }
    }

    /**
     * The plugin {@code texts} holds; empty when the root pom is missing or does not read, or when no module or
     * several declare one.
     */
    public static Optional<Found> find(Texts texts) throws IOException {
        Optional<String> root = texts.pom("");
        if (root.isEmpty()) return Optional.empty();
        Path file = Files.createTempFile("plugin-modules", ".xml");
        try {
            Files.writeString(file, root.get());
            if (declares(file)) return Optional.of(new Found("", Poms.coordinate(file).artifactId()));
            // A catalog entry's repository is anyone's: a module is a plain folder name, its artifactId a Maven
            // name, and only so many are read, or the repository names no plugin.
            List<String> modules = Poms.modules(file);
            if (modules.size() > MAX_MODULES || !modules.stream().allMatch(m -> NAME.matcher(m).matches())) {
                return Optional.empty();
            }
            List<Found> found = new ArrayList<>();
            for (String module : modules) {
                Optional<String> text = texts.pom(module);
                if (text.isEmpty()) continue;
                Files.writeString(file, text.get());
                if (!declares(file)) continue;
                String artifactId = Poms.coordinate(file).artifactId();
                if (!NAME.matcher(artifactId).matches()) return Optional.empty();
                found.add(new Found(module, artifactId));
            }
            return found.size() == 1 ? Optional.of(found.getFirst()) : Optional.empty();
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** The plugin's folder in the working copy {@code dir}: its one plugin module, else {@code dir} itself. */
    public static Path local(Path dir) {
        try {
            return find(module -> {
                Path pom = (module.isEmpty() ? dir : dir.resolve(module)).resolve("pom.xml");
                return Files.isRegularFile(pom) ? Optional.of(Files.readString(pom)) : Optional.empty();
            }).filter(f -> !f.root()).map(f -> dir.resolve(f.module())).orElse(dir);
        } catch (IOException unreadable) {
            return dir;
        }
    }

    private static boolean declares(Path pom) throws IOException {
        String value = Poms.properties(pom).get(PluginPoms.PROPERTY);
        return value != null && !value.isBlank();
    }
}
