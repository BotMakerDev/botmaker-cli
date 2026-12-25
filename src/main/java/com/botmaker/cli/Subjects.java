// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.engine.PluginModel;
import com.botmaker.cli.project.PluginModules;
import com.botmaker.cli.project.Poms;
import com.botmaker.cli.validate.LastRelease;
import com.botmaker.cli.validate.NameCheck;
import com.botmaker.cli.validate.PluginSubject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turning "this directory" or "this coordinate" into the resolved facts {@code PluginValidator} needs.
 *
 * <p>Every process spawn and every download in validation happens here, which is what lets the validator
 * itself be a pure library with two callers in two repositories. The two entry points are deliberately
 * different questions: {@link #fromDirectory} validates the build in front of you, and
 * {@link #fromCoordinate} validates what the world can actually download — the one the registry's CI asks,
 * and the only one that catches a plugin that works locally and publishes a pom nobody can resolve.
 *
 * <p><b>Public, and only {@link #fromCoordinate} is.</b> The catalog's check
 * ({@link com.botmaker.cli.catalog.PluginChecks}) resolves a published coordinate through this same class,
 * so that "the check downloads what a bot project would download" is one implementation rather than two.
 * {@link #fromDirectory} stays package-private: a working copy is the author's question, and the catalog
 * has no working copy to ask about.
 *
 * <p>What it fetches (a published pom, the last release's jars) is in temporary folders a {@link PluginSubject} names,
 * kept until {@link #close}: close once the subjects have been checked. A closed one can be asked again.
 */
public final class Subjects implements AutoCloseable {

    private final Console console;
    private final Mvn mvn;
    private final List<TempFolder> folders = new ArrayList<>();

    public Subjects(Console console, Mvn mvn) {
        this.console = console;
        this.mvn = mvn;
    }

    /** Deletes what the subjects resolved so far were fetched into. */
    @Override
    public synchronized void close() {
        folders.forEach(TempFolder::close);
        folders.clear();
    }

    private synchronized Path folder(String prefix) throws IOException {
        TempFolder folder = TempFolder.create(prefix);
        folders.add(folder);
        return folder.path();
    }

    /**
     * A working copy: its own {@code target/classes} first, then its resolved runtime classpath.
     *
     * <p>{@code target/classes} leads because it is the plugin being validated and everything after it is
     * background; the loader is child-first for non-contract names, so an entry earlier on this list is the
     * one a plugin's own class resolves from.
     *
     * @param build whether to compile first. Compiling is the default because validating a stale
     *              {@code target/classes} answers a question about a build the author has already replaced
     * @param given the working copy, or its root when the plugin is one module of it ({@link PluginModules}): that
     *              module is the subject, built from the root so its sibling library is built with it
     */
    PluginSubject fromDirectory(Path given, boolean build) throws IOException {
        Path dir = PluginModules.local(given);
        Path pom = dir.resolve("pom.xml");
        if (!Files.isRegularFile(pom)) {
            throw new IOException("no pom.xml in " + dir.toAbsolutePath()
                    + " — point `botmaker plugin validate` at a plugin project, or pass --coordinate G:A:V");
        }
        if (build) {
            console.step("Compiling…");
            Mvn.Result compiled = mvn.run(given, "-q", "-DskipTests", "compile");
            if (!compiled.ok()) {
                throw new IOException("the plugin does not compile:\n" + compiled.tail(20));
            }
        }
        Path classes = dir.resolve("target/classes");
        if (!Files.isDirectory(classes)) {
            throw new IOException("no target/classes in " + dir.toAbsolutePath()
                    + " — drop --no-build, or run `mvn compile` first");
        }
        List<Path> classpath = new ArrayList<>();
        classpath.add(classes);
        classpath.addAll(runtimeClasspath(dir, pom));
        Poms.Dependency self = Poms.coordinate(pom);
        Optional<List<String>> tags = Shell.capture(dir, "git", "tag", "--merged", "HEAD")
                .map(out -> out.lines().map(String::strip).filter(t -> !t.isEmpty()).toList());
        boolean shallow = Shell.capture(dir, "git", "rev-parse", "--is-shallow-repository")
                .map(out -> out.strip().equals("true")).orElse(false);
        LastRelease last = tags.isEmpty()
                ? LastRelease.unknown(dir.toAbsolutePath() + " is not a git working copy, and its newest tag is its"
                        + " last release")
                : tags.get().isEmpty() && shallow
                ? LastRelease.unknown(dir.toAbsolutePath() + " is a shallow clone with no tags: fetch them"
                        + " (`git fetch --tags --unshallow`) to compare with the last release")
                : lastRelease(self.groupId(), self.artifactId(), self.version(), tags.get(), pom,
                        libraryNow(given, dir, pom, classpath));
        return PluginSubject.local(classpath, pom).after(last);
    }

    /**
     * Every tag of the GitHub repository a JitPack coordinate is built from, read by {@code git ls-remote}; empty when
     * the groupId is not JitPack's {@code com.github.<owner>} or the repository did not answer.
     */
    private static Optional<List<String>> publishedTags(Path work, String groupId, String artifactId) {
        Optional<String> url = repositoryUrl(groupId, artifactId);
        if (url.isEmpty()) return Optional.empty();
        return Shell.capture(work, "git", "ls-remote", "--tags", "--refs", url.get()).map(out -> out.lines()
                .filter(line -> line.contains("refs/tags/"))
                .map(line -> line.substring(line.indexOf("refs/tags/") + "refs/tags/".length()))
                .toList());
    }

    /**
     * The GitHub repository JitPack builds a coordinate from: {@code com.github.<owner>:<repo>} for a repository's
     * one artifact, {@code com.github.<owner>.<repo>:<module>} for a module of a multi-module one (the SDK's
     * {@code com.github.BotMakerDev.botmaker-sdk:sdk-plugin}, 2026-12-19). Empty when the groupId is not JitPack's.
     */
    static Optional<String> repositoryUrl(String groupId, String artifactId) {
        if (!groupId.startsWith(JITPACK_GROUP)) return Optional.empty();
        String[] parts = groupId.substring(JITPACK_GROUP.length()).split("\\.", 2);
        if (parts[0].isEmpty()) return Optional.empty();
        String repository = parts.length == 2 ? parts[1] : artifactId;
        return Optional.of("https://github.com/" + parts[0] + "/" + repository + ".git");
    }

    private static final String JITPACK_GROUP = "com.github.";

    /** {@code 1.2.3}, {@code v1.2.3}, {@code 1.2.3-SNAPSHOT}: the three numbers. */
    private static final Pattern VERSION = Pattern.compile("v?(\\d+)\\.(\\d+)\\.(\\d+)(-SNAPSHOT)?");

    private LastRelease lastRelease(String groupId, String artifactId, String version,
                                    Optional<List<String>> tags, Path pom, Path libraryNow) throws IOException {
        if (tags.isEmpty()) {
            return LastRelease.unknown("no list of " + groupId + ":" + artifactId + "'s releases: it is not a JitPack"
                    + " coordinate of a GitHub repository, or GitHub did not answer");
        }
        return lastRelease(groupId, artifactId, version, tags.get(), pom, libraryNow);
    }

    /** The library a plugin's artifactId names by the naming standard ({@value NameCheck#SUFFIX}); empty for none. */
    private static Optional<String> libraryId(String artifactId) {
        if (!artifactId.endsWith(NameCheck.SUFFIX) || artifactId.length() == NameCheck.SUFFIX.length()) {
            return Optional.empty();
        }
        return Optional.of(artifactId.substring(0, artifactId.length() - NameCheck.SUFFIX.length()));
    }

    /** The library's groupId as {@code pom} names it, the plugin's own when written as a property or with no pom. */
    private static String libraryGroup(Path pom, String libraryId, String own) throws IOException {
        if (pom == null) return own;
        return Poms.dependencies(pom).stream().filter(d -> d.artifactId().equals(libraryId))
                .map(Poms.Dependency::groupId).filter(g -> g != null && !g.isEmpty() && !g.contains("${"))
                .findFirst().orElse(own);
    }

    /**
     * The library the build pins now: a sibling module's {@code target/classes} when {@code dir} is one module of an
     * aggregator that lists the library too (the classpath resolved for the module alone names the local repository's
     * jar, older than the sibling's build), else the classpath's entry for it; {@code null} for none.
     */
    private static Path libraryNow(Path given, Path dir, Path pom, List<Path> classpath) throws IOException {
        Poms.Dependency self = Poms.coordinate(pom);
        Optional<String> libraryId = libraryId(self.artifactId());
        if (libraryId.isEmpty()) return null;
        String group = libraryGroup(pom, libraryId.get(), self.groupId());
        Path module = dir.toAbsolutePath().normalize();
        Path parent = module.getParent();
        // Only when the compile ran from the aggregator: given the module alone, the sibling was not built with it.
        if (parent != null && parent.equals(given.toAbsolutePath().normalize())) {
            for (String sibling : Poms.modules(parent.resolve("pom.xml"))) {
                Path classes = parent.resolve(sibling).normalize().resolve("target/classes");
                if (Files.isDirectory(classes) && isLibrary(classes, group, libraryId.get())) return classes;
            }
        }
        return libraryEntry(self.groupId(), self.artifactId(), pom, classpath);
    }

    /** The classpath's entry for the library {@code artifactId} names by the naming standard; {@code null} for none. */
    private static Path libraryEntry(String groupId, String artifactId, Path pom, List<Path> classpath)
            throws IOException {
        Optional<String> libraryId = libraryId(artifactId);
        if (libraryId.isEmpty()) return null;
        String group = libraryGroup(pom, libraryId.get(), groupId);
        for (Path entry : classpath) {
            if (isLibrary(entry, group, libraryId.get())) return entry;
        }
        return null;
    }

    /**
     * The library the last release pinned beside the one the build pins now ({@code now}): its pom's dependency on the
     * library by the naming standard, its version as that pom writes it ({@code ${project.version}} the release's own),
     * fetched as any coordinate is. {@code null} when the plugin names no library so.
     */
    private LastRelease.Library pinned(Path work, String groupId, String artifactId, String last, Path pom, Path now)
            throws IOException {
        Optional<String> libraryId = libraryId(artifactId);
        if (libraryId.isEmpty()) return null;
        String group = libraryGroup(pom, libraryId.get(), groupId);
        String name = group + ":" + libraryId.get();
        if (now == null) return LastRelease.Library.unknown(name, "the build's classpath has no " + name);
        Path released = fetched(work, groupId + ":" + artifactId + ":" + last, "pom",
                artifactId + "-" + last + ".pom");
        if (released == null) {
            return LastRelease.Library.unknown(name, "could not fetch the pom of " + last + ", to read the " + name
                    + " it pinned");
        }
        Optional<Poms.Dependency> dependency = Poms.dependencies(released).stream()
                .filter(d -> d.artifactId().equals(libraryId.get())).findFirst();
        if (dependency.isEmpty()) return LastRelease.Library.of(name, null, now);
        Map<String, String> properties = new HashMap<>(Poms.properties(released));
        properties.put("project.version", last);
        String version = Poms.interpolate(dependency.get().version(), properties);
        if (version.isBlank() || version.contains("${")) {
            return LastRelease.Library.unknown(name, last + "'s pom pins " + name + " at '"
                    + dependency.get().version() + "', a version it does not write out");
        }
        // The group as that release named it: a library may have moved coordinate since.
        String then = Poms.interpolate(dependency.get().groupId(), properties);
        String coordinate = (then.isBlank() || then.contains("${") ? group : then) + ":" + libraryId.get() + ":"
                + version;
        console.step("Fetching " + coordinate + ", the library " + last + " pinned…");
        Path jar = fetched(work, coordinate, "jar", libraryId.get() + "-" + version + ".jar");
        return jar == null
                ? LastRelease.Library.unknown(name, "could not fetch " + coordinate + ", the library " + last
                        + " pinned, to compare with")
                : LastRelease.Library.of(name, jar, now);
    }

    /**
     * The newest of {@code tags} older than {@code version} (the newest of all when {@code version} is no
     * {@code X.Y.Z}), its jar and sources jar fetched as any coordinate is, into a temporary folder deleted by
     * {@link #close}. None when no tag is a version.
     */
    LastRelease lastRelease(String groupId, String artifactId, String version, List<String> tags, Path pom,
                            Path libraryNow) throws IOException {
        String last = previous(tags, version);
        if (last == null) return LastRelease.none();
        String coordinate = groupId + ":" + artifactId + ":" + last;
        Path work = folder("botmaker-last");
        Files.writeString(work.resolve("pom.xml"), resolverPom(List.of()));
        console.step("Fetching " + coordinate + ", the last release…");
        Path jar = fetched(work, coordinate, "jar", artifactId + "-" + last + ".jar");
        if (jar == null) {
            return LastRelease.unknown("could not fetch " + coordinate + ", the last release, to compare with");
        }
        return LastRelease.of(last, jar, fetched(work, coordinate, "jar:sources", artifactId + "-" + last
                + "-sources.jar")).pinning(pinned(work, groupId, artifactId, last, pom, libraryNow));
    }

    private Path fetched(Path work, String coordinate, String kind, String file) throws IOException {
        Mvn.Result copied = mvn.run(work, "-q", "dependency:copy", "-Dartifact=" + coordinate + ":" + kind,
                "-DoutputDirectory=" + work);
        Path out = work.resolve(file);
        return copied.ok() && Files.isRegularFile(out) ? out : null;
    }

    /** The newest of {@code tags} that is a version older than {@code version}, of all when it is none; else null. */
    static String previous(List<String> tags, String version) {
        int[] checked = numbers(version);
        String last = null;
        int[] best = null;
        for (String tag : tags) {
            int[] numbers = numbers(tag);
            if (numbers == null || tag.endsWith("-SNAPSHOT")) continue;
            if (checked != null && Arrays.compare(numbers, checked) >= 0) continue;
            if (best == null || Arrays.compare(numbers, best) > 0) {
                best = numbers;
                last = tag;
            }
        }
        return last;
    }

    private static int[] numbers(String version) {
        Matcher matcher = version == null ? null : VERSION.matcher(version.strip());
        if (matcher == null || !matcher.matches()) return null;
        try {
            return new int[]{Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3))};
        } catch (NumberFormatException tooLarge) {
            return null; // Digits no version has: a tag of another kind, a date with its time.
        }
    }

    /**
     * A published coordinate, resolved exactly as a bot project would resolve it.
     *
     * <p>The pom is fetched as well as the jar, because {@link com.botmaker.cli.validate.Check#POM_SCOPES}
     * asks what the <em>published</em> pom declares — and a plugin whose working copy is right and whose
     * published pom says {@code 0.0.0-SNAPSHOT} is a real failure mode this project has shipped before.
     */
    public PluginSubject fromCoordinate(String coordinate) throws IOException {
        return fromCoordinates(List.of(coordinate));
    }

    /**
     * Several coordinates on <b>one</b> classpath, which is what a host's own bundled set is.
     *
     * <p>Needed because a plugin's dependency may be {@code optional} and therefore not transitive: the SDK
     * declares {@code botmaker-plugin-toolkit} that way, so resolving {@code botmaker-sdk} alone yields a
     * classpath its own plugin cannot be constructed from. Whoever puts a plugin on a classpath supplies
     * what that plugin needs — Studio does it with a {@code runtime} dependency, and this does it by naming
     * both coordinates.
     *
     * <p>The first coordinate is the subject: its published pom is the one the scope check reads.
     */
    public PluginSubject fromCoordinates(List<String> coordinates) throws IOException {
        if (coordinates.isEmpty()) {
            throw new IOException("no coordinate to resolve");
        }
        List<String[]> split = new ArrayList<>();
        for (String coordinate : coordinates) {
            String[] parts = coordinate.split(":");
            if (parts.length != 3) {
                throw new IOException("expected a coordinate of the form groupId:artifactId:version, got '"
                        + coordinate + "'");
            }
            split.add(parts);
        }
        String coordinate = String.join(" + ", coordinates);
        String[] parts = split.getFirst();
        Path work = folder("botmaker-validate");
        Path pom = work.resolve("pom.xml");
        Files.writeString(pom, resolverPom(split));

        console.step("Resolving " + coordinate + "…");
        List<Path> classpath = new ArrayList<>(runtimeClasspath(work, pom));
        if (classpath.isEmpty()) {
            throw new IOException(coordinate + " resolved to an empty classpath");
        }

        Mvn.Result copied = mvn.run(work, "-q", "dependency:copy",
                "-Dartifact=" + String.join(":", parts) + ":pom", "-DoutputDirectory=" + work);
        Path published = work.resolve(parts[1] + "-" + parts[2] + ".pom");
        if (!copied.ok() || !Files.isRegularFile(published)) {
            console.warn("could not fetch the published pom for " + coordinate
                    + "; the dependency-scope check will be skipped");
            published = null;
        }
        return new PluginSubject(classpath, published, null,
                lastRelease(parts[0], parts[1], parts[2], publishedTags(work, parts[0], parts[1]), published,
                        libraryEntry(parts[0], parts[1], published, classpath)));
    }


    /**
     * {@code dependency:build-classpath} at runtime scope.
     *
     * <p>Runtime rather than test, and runtime rather than compile: it is exactly the set a host would put
     * on the loader. A {@code compile} contract does appear in it, as it does on a bot's classpath, and is
     * harmless for the same reason there: {@code PluginLoader} is parent-first for the contract's package,
     * so the copy on this list is never the one a plugin links against.
     */
    private List<Path> runtimeClasspath(Path dir, Path pom) throws IOException {
        Path out = dir.resolve("target/botmaker-classpath.txt");
        // mdep.outputFile does not create its parent, and a pom-packaged throwaway has no target/ at all.
        Files.createDirectories(out.getParent());
        Mvn.Result result = mvn.run(dir, "-q", "-f", pom.toString(), "dependency:build-classpath",
                "-DincludeScope=runtime", "-Dmdep.outputFile=" + out);
        if (!result.ok()) {
            throw new IOException("could not resolve the plugin's dependencies:\n" + result.tail(20));
        }
        return entries(out);
    }

    /**
     * The plugin engine's model of a working copy ({@code plugin check}), compiled from {@code given} (the root when the
     * plugin is one of its modules, so the sibling library resolves to its {@code target/classes}). The library is the
     * dependency the plugin's artifactId names without {@value NameCheck#SUFFIX}, the naming standard's pair. A pom whose
     * {@value #LIBRARY} is {@value #NO_LIBRARY} says it has none; one found all the same is compared.
     */
    public PluginModel model(Path given) throws IOException {
        Path dir = PluginModules.local(given);
        Path pom = dir.resolve("pom.xml");
        if (!Files.isRegularFile(pom)) {
            throw new IOException("no pom.xml in " + dir.toAbsolutePath() + " — point `botmaker plugin check` at a"
                    + " plugin project");
        }
        Poms.Dependency self = Poms.coordinate(pom);
        String artifactId = self.artifactId();
        boolean byDesign = NO_LIBRARY.equals(Poms.properties(pom).getOrDefault(LIBRARY, "").strip());
        String libraryId = libraryId(artifactId).orElse(null);
        if (libraryId == null && !byDesign) {
            throw new IOException("'" + artifactId + "' does not end in " + NameCheck.SUFFIX + ": the engine finds a"
                    + " plugin's library by the naming standard, a library <name> and its plugin <name>-plugin");
        }
        String libraryGroup = libraryId == null ? null : libraryGroup(pom, libraryId, self.groupId());
        // Given the plugin module itself, the build still runs from the aggregator listing it: alone, Maven would read
        // the library from the local repository, a jar older than the sibling's sources.
        Path parent = dir.getParent();
        Path parentPom = parent == null ? null : parent.resolve("pom.xml");
        Path root = parentPom != null && Files.isRegularFile(parentPom) && Poms.modules(parentPom).stream()
                .anyMatch(m -> parent.resolve(m).normalize().equals(dir.normalize())) ? parent : given;
        console.step("Compiling…");
        // Relative, so each module of the reactor writes its own and the plugin's is read; compile scope, since the
        // sources are read against what they compile against, the provided contract with it.
        Mvn.Result built = mvn.run(root, "-q", "-DskipTests", "compile", "dependency:build-classpath",
                "-DincludeScope=compile", "-Dmdep.outputFile=target/" + ENGINE_CLASSPATH);
        if (!built.ok()) {
            throw new IOException("the plugin does not compile:\n" + built.tail(20));
        }
        List<Path> classpath = entries(dir.resolve("target").resolve(ENGINE_CLASSPATH));
        Path library = null;
        for (Path entry : classpath) {
            if (libraryId != null && isLibrary(entry, libraryGroup, libraryId)) {
                library = entry;
                break;
            }
        }
        if (library == null) {
            // A plugin of no library of its own (basics-plugin, whose library is the JDK) still has glue to show.
            String setting = "<" + LIBRARY + ">" + NO_LIBRARY + "</" + LIBRARY + ">";
            return PluginModel.withoutLibrary(dir, classpath, byDesign
                    ? "the plugin's pom says it has none, with " + setting + ", so nothing is compared"
                    : "the plugin depends on no '" + libraryId + "', its library by the naming standard; a plugin"
                    + " meant to have none says " + setting + " in its pom", byDesign);
        }
        Path found = library;
        return PluginModel.read(dir, library, classpath.stream().filter(e -> !e.equals(found)).toList());
    }

    private static final String ENGINE_CLASSPATH = "botmaker-engine-classpath.txt";

    /** The property by which a plugin's pom says it has no library; in a bot's pom, {@code true} makes it a library. */
    private static final String LIBRARY = "botmaker.library";
    private static final String NO_LIBRARY = "none";

    /**
     * Whether a classpath entry is the artifact {@code groupId:artifactId}: a reactor module's {@code target/classes}
     * whose pom names it, or a jar of the local repository's {@code <group path>/<artifactId>/<version>/…jar}.
     */
    private static boolean isLibrary(Path entry, String groupId, String artifactId) throws IOException {
        if (Files.isDirectory(entry)) {
            Path pom = entry.getParent() == null || entry.getParent().getParent() == null ? null
                    : entry.getParent().getParent().resolve("pom.xml");
            if (pom == null || !Files.isRegularFile(pom)) return false;
            Poms.Dependency coordinate = Poms.coordinate(pom);
            return coordinate.artifactId().equals(artifactId) && groupId.equals(coordinate.groupId());
        }
        Path version = entry.getParent();
        Path artifact = version == null ? null : version.getParent();
        if (artifact == null || !artifact.getFileName().toString().equals(artifactId)) return false;
        Path group = artifact.getParent();
        for (String segment : reversed(groupId.split("\\."))) {
            if (group == null || !group.getFileName().toString().equals(segment)) return false;
            group = group.getParent();
        }
        return true;
    }

    private static String[] reversed(String[] parts) {
        String[] out = new String[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = parts[parts.length - 1 - i];
        }
        return out;
    }

    /** The entries of a {@code dependency:build-classpath} output file; none when it is missing or empty. */
    private static List<Path> entries(Path out) throws IOException {
        if (!Files.isRegularFile(out)) {
            return List.of();
        }
        String text = Files.readString(out).trim();
        if (text.isEmpty()) {
            return List.of();
        }
        List<Path> classpath = new ArrayList<>();
        for (String entry : text.split(java.io.File.pathSeparator)) {
            if (!entry.isBlank()) {
                classpath.add(Path.of(entry.trim()));
            }
        }
        return classpath;
    }

    /**
     * A throwaway pom whose only job is to have one dependency Maven can resolve.
     *
     * <p>JitPack is declared because that is where every BotMaker coordinate lives and where a plugin built
     * from a GitHub tag will live too. Central needs no declaration.
     */
    private static String resolverPom(List<String[]> coordinates) {
        StringBuilder dependencies = new StringBuilder();
        for (String[] parts : coordinates) {
            dependencies.append("""
                                <dependency>
                                    <groupId>%s</groupId>
                                    <artifactId>%s</artifactId>
                                    <version>%s</version>
                                </dependency>
                    """.formatted(parts[0], parts[1], parts[2]));
        }
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.botmaker.cli</groupId>
                    <artifactId>validate-subject</artifactId>
                    <version>0-SNAPSHOT</version>
                    <packaging>pom</packaging>
                    <repositories>
                        <repository>
                            <id>jitpack.io</id>
                            <url>https://jitpack.io</url>
                        </repository>
                    </repositories>
                    <dependencies>
                %s    </dependencies>
                </project>
                """.formatted(dependencies);
    }
}
