// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.project.PluginModules;
import com.botmaker.cli.project.Poms;
import com.botmaker.cli.validate.PluginValidator;
import com.botmaker.plugin.host.PluginPoms;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * {@link DerivedFacts} read from each approved release's {@code pom.xml} at its pinned commit, as data: no build,
 * no entry's code.
 *
 * <p>The XML parser refuses a {@code DOCTYPE} ({@link Poms}), so a pom cannot reach a file or the network through
 * an entity. A {@code ${…}} resolves from the pom's own {@code <properties>} only; a value left unresolved is that
 * fact missing, never the literal text.
 */
public final class PomFacts {

    /**
     * A pom at a ref (a release's pinned commit), fetched as text; empty when there is none. One that could not be
     * asked for throws {@link UncheckedIOException}.
     */
    @FunctionalInterface
    public interface Source {
        Optional<String> pom(String repo, String ref);

        /** Any other file of the repository at the ref, a module's pom; empty when there is none. */
        default Optional<String> raw(String repo, String ref, String path) {
            return Optional.empty();
        }
    }

    /** Where {@code botmaker-plugin-parent} lives, and the property its dependencyManagement pins the contract by. */
    private static final String PARENT_REPO = "BotMakerDev/" + PluginValidator.PARENT_ARTIFACT;
    private static final String CONTRACT_PROPERTY = "botmaker.studioapi.version";

    private PomFacts() {}

    /**
     * Every approved release's facts, each pom read at the release's pinned commit. A release whose pom could not
     * be fetched or parsed has none, which the builder answers with the previous row's while the pin holds.
     *
     * @param pluginRepos the catalog's plugins' {@code owner/repo} by {@code groupId:artifactId} ({@link #key})
     */
    public static DerivedFacts read(List<? extends Entry> entries, Source poms, Map<String, String> pluginRepos) {
        Map<String, Map<String, DerivedFacts.PluginFacts>> plugins = new HashMap<>();
        Map<String, Map<String, List<DerivedFacts.Pin>>> bots = new HashMap<>();
        Map<String, Map<String, List<Platform>>> platforms = new HashMap<>();
        for (Entry entry : entries) {
            for (ApprovedRelease release : entry.releases()) {
                try {
                    Optional<String> text = poms.pom(entry.repo(), release.commit());
                    if (text.isEmpty()) continue;
                    Path pom = Files.createTempFile("catalog-pom", ".xml");
                    try {
                        Files.writeString(pom, text.get());
                        // Read before the maps are touched: a pom that does not parse leaves no empty row.
                        switch (entry) {
                            case PluginEntry plugin -> {
                                DerivedFacts.PluginFacts read = plugin(pom, plugin, pluginRepos, poms,
                                        release.commit());
                                plugins.computeIfAbsent(plugin.repo(), k -> new HashMap<>()).put(release.tag(), read);
                            }
                            case BotEntry bot -> {
                                List<DerivedFacts.Pin> read = pins(pom, pluginRepos);
                                List<Platform> systems = listedPlatforms(pom);
                                bots.computeIfAbsent(bot.repo(), k -> new HashMap<>()).put(release.tag(), read);
                                platforms.computeIfAbsent(bot.repo(), k -> new HashMap<>()).put(release.tag(), systems);
                            }
                        }
                    } finally {
                        Files.deleteIfExists(pom);
                    }
                } catch (IOException e) {
                    System.err.println("no facts for " + EntryPath.of(entry) + ": its pom at " + release.tag()
                            + " does not parse");
                } catch (UncheckedIOException e) {
                    System.err.println("no facts for " + EntryPath.of(entry) + ": its pom at " + release.tag()
                            + " could not be fetched: " + e.getCause().getMessage());
                }
            }
        }
        return new DerivedFacts(plugins, bots, platforms);
    }

    /**
     * The known systems a bot's pom names in {@link Platform#PROPERTY}, every known one when it names none; an id
     * this BotMaker does not know is left out ({@link BotChecks#checkPom} refuses it).
     */
    public static List<Platform> platforms(Path pom) throws IOException {
        return Platform.parse(Poms.properties(pom).get(Platform.PROPERTY));
    }

    /**
     * What the catalog lists for a release: the systems the pom names, or none when it names none, which a reader
     * takes as every system ({@link Catalog.Bot.Release#runsOn}) — so a system BotMaker learns later is not ruled out.
     */
    static List<Platform> listedPlatforms(Path pom) throws IOException {
        String value = Poms.properties(pom).get(Platform.PROPERTY);
        return value == null || value.isBlank() ? List.of() : Platform.parse(value);
    }

    /**
     * A plugin's name (its pom's {@code <name>}, else the repository name), contract floor, editor dependencies and
     * the catalog plugins it declares.
     *
     * <p>A plugin on {@code botmaker-plugin-parent} declares the contract with no version: the parent's
     * {@code dependencyManagement} pins it as {@code ${botmaker.studioapi.version}}. That parent's pom is read at
     * the tag the plugin names, through {@code poms}, and the plugin's own properties override its own, as Maven does.
     *
     * <p>A plugin that is one module of its repository ({@link PluginModules}, 2026-12-19) is read off that module's
     * pom at {@code ref}, under the root pom it names as its parent: the root's properties under its own, a
     * dependency it declares with no version at the root's managed one, and the contract by the root's parent.
     */
    static DerivedFacts.PluginFacts plugin(Path pom, PluginEntry entry, Map<String, String> pluginRepos, Source poms,
                                           String ref) throws IOException {
        String rootText = Files.readString(pom);
        Optional<PluginModules.Found> found = PluginModules.find(module -> module.isEmpty()
                ? Optional.of(rootText) : poms.raw(entry.repo(), ref, module + "/pom.xml"));
        // A repository of modules none of which reads as the plugin (one not fetched, or two declaring) gives no
        // facts, never its root's: a row under the repository's coordinate would name a pom JitPack serves no jar of.
        if (found.isEmpty() && !Poms.modules(pom).isEmpty()) {
            throw new IOException("no one module of " + entry.repo() + " declares " + PluginPoms.PROPERTY);
        }
        if (found.isEmpty() || found.get().root()) return plugin(pom, pom, entry, pluginRepos, poms, null);
        Optional<String> text = poms.raw(entry.repo(), ref, found.get().module() + "/pom.xml");
        if (text.isEmpty()) throw new IOException(found.get().module() + "/pom.xml did not read twice");
        Path module = Files.createTempFile("catalog-module-pom", ".xml");
        try {
            Files.writeString(module, text.get());
            String[] slug = entry.repo().split("/", 2);
            return plugin(module, pom, entry, pluginRepos, poms, found.get().coordinate(slug[0], slug[1]));
        } finally {
            Files.deleteIfExists(module);
        }
    }

    /** The facts of {@code pom} under {@code root} ({@code pom} itself when it is the root). */
    private static DerivedFacts.PluginFacts plugin(Path pom, Path root, PluginEntry entry,
                                                   Map<String, String> pluginRepos, Source poms, String coordinate)
            throws IOException {
        boolean module = !pom.equals(root);
        Map<String, String> properties = new HashMap<>();
        if (module) properties.putAll(Poms.properties(root));
        properties.putAll(Poms.properties(pom));
        String name = resolved(Poms.name(pom), properties).orElse(entry.name());
        List<Poms.Dependency> declared = module
                ? withManaged(Poms.dependencies(pom), Poms.managed(root)) : Poms.dependencies(pom);
        Optional<Poms.Dependency> declaredContract =
                Poms.find(declared, PluginValidator.CONTRACT_GROUP, PluginValidator.CONTRACT_ARTIFACT);
        String contract = (declaredContract.isPresent() && declaredContract.get().version().isBlank()
                ? managedContract(root, properties, poms)
                : declaredContract.flatMap(d -> resolved(d.version(), properties))).orElse(null);
        return new DerivedFacts.PluginFacts(name, contract, editorDependencies(declared, properties),
                pins(declared, properties, pluginRepos), coordinate);
    }

    /** {@code declared}, each one with no version at the version {@code managed} gives it. */
    private static List<Poms.Dependency> withManaged(List<Poms.Dependency> declared, List<Poms.Dependency> managed) {
        return declared.stream().map(d -> !d.version().isBlank() ? d : Poms.find(managed, d.groupId(), d.artifactId())
                .map(m -> new Poms.Dependency(d.groupId(), d.artifactId(), m.version(), d.scope(), d.optional()))
                .orElse(d)).toList();
    }

    /**
     * The catalog plugins a pom declares, each at its version with the pom's properties applied. An unresolved
     * version stays as written, so the check and the builder refuse it by name.
     */
    public static List<DerivedFacts.Pin> pins(Path pom, Map<String, String> pluginRepos) throws IOException {
        return pins(Poms.dependencies(pom), Poms.properties(pom), pluginRepos);
    }

    private static List<DerivedFacts.Pin> pins(List<Poms.Dependency> declared, Map<String, String> properties,
                                               Map<String, String> pluginRepos) {
        List<DerivedFacts.Pin> pins = new ArrayList<>();
        for (Poms.Dependency dependency : declared) {
            String repo = pluginRepos.get(key(dependency.groupId(), dependency.artifactId()));
            if (repo != null) {
                pins.add(new DerivedFacts.Pin(repo, Poms.interpolate(dependency.version(), properties).trim()));
            }
        }
        return List.copyOf(pins);
    }

    /**
     * Every {@code optional} dependency at a resolved version: what a project adding the plugin does not get
     * transitively. JavaFX (the host's own, parent-first) and the contract and toolkit (a bot's pom must declare
     * neither) are left out.
     */
    static List<String> editorDependencies(List<Poms.Dependency> declared, Map<String, String> properties) {
        List<String> companions = new ArrayList<>();
        for (Poms.Dependency dependency : declared) {
            if (!dependency.optional() || "org.openjfx".equals(dependency.groupId())) continue;
            if (PluginValidator.contractGroup(dependency.groupId())
                    && (PluginValidator.CONTRACT_ARTIFACT.equals(dependency.artifactId())
                    || PluginValidator.TOOLKIT_ARTIFACT.equals(dependency.artifactId()))) {
                continue;
            }
            resolved(dependency.version(), properties)
                    .ifPresent(version -> companions.add(dependency.coordinate() + ":" + version));
        }
        return List.copyOf(companions);
    }

    /** How the catalog keys a coordinate: {@code groupId:artifactId}, lower case, since JitPack ignores case. */
    public static String key(String groupId, String artifactId) {
        return (groupId + ":" + artifactId).toLowerCase(Locale.ROOT);
    }

    /** The contract version {@code botmaker-plugin-parent} manages for this pom, or empty for any other parent. */
    private static Optional<String> managedContract(Path pom, Map<String, String> own, Source poms) throws IOException {
        Optional<Poms.Dependency> parent = Poms.parent(pom).filter(p -> PluginValidator.contractGroup(p.groupId())
                && PluginValidator.PARENT_ARTIFACT.equals(p.artifactId()) && !p.version().isBlank());
        if (parent.isEmpty()) return Optional.empty();
        Optional<String> text = poms.pom(PARENT_REPO, parent.get().version());
        if (text.isEmpty()) return Optional.empty();
        Path parentPom = Files.createTempFile("catalog-parent-pom", ".xml");
        try {
            Files.writeString(parentPom, text.get());
            Map<String, String> properties = new HashMap<>(Poms.properties(parentPom));
            properties.putAll(own);
            return resolved("${" + CONTRACT_PROPERTY + "}", properties);
        } finally {
            Files.deleteIfExists(parentPom);
        }
    }

    private static Optional<String> resolved(String value, Map<String, String> properties) {
        String out = Poms.interpolate(value, properties).trim();
        return out.isEmpty() || out.contains("${") ? Optional.empty() : Optional.of(out);
    }
}
