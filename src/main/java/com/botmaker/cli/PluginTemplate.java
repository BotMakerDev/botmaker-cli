// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.validate.PluginValidator;

import javax.lang.model.SourceVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The example plugin {@code botmaker plugin new} copies, and the renaming that makes it somebody's plugin.
 *
 * <p><b>The skeleton is a project that compiled.</b> {@code botmaker-plugin-archetype} is the example plugin
 * itself, built and tested by its own CI, and its build zips its sources as the {@code template} artifact this
 * jar bundles ({@link #RESOURCE}). It was a {@code maven-archetype} until 2026-10-19: Velocity templates no
 * build compiled, which drifted from the toolkit twice before a test here caught it, ate every {@code ##}
 * heading and could not ship a {@code .gitignore}.
 *
 * <p><b>A plugin is two modules</b> (the naming standard, 2026-12-19): the library {@value #LIBRARY} and the plugin
 * {@value #LIBRARY}{@code -plugin}, under the repository's pom, made the new plugin's {@code <name>} and
 * {@code <name>-plugin}, its name the artifact id less a trailing {@code -plugin}.
 *
 * <p>What a copy changes is the whole of what makes the example the author's, each found by an anchor the
 * example keeps, and a template without one is refused rather than copied half-renamed:
 * <ul>
 *   <li>the package {@value #PACKAGE}, in every source and page and in the plugin pom's {@code botmaker.plugin}
 *       class, and the directories under each module's {@code src/main/java} and {@code src/test/java};</li>
 *   <li>the classes named {@value #CLASS_PREFIX}<i>Something</i> — {@code ExamplePlugin}, {@code ExampleTypes}, … —
 *       named after the plugin instead (2026-10-28), in the sources, the pages, the file names and the pom's
 *       {@code botmaker.plugin};</li>
 *   <li>the name a user reads, the literal {@value #NAME} in the sources and the poms' {@code <name>};</li>
 *   <li>the modules' folders, and each pom's marked regions: the repository pom's {@code coordinates} and
 *       {@code modules} replaced and its {@code drop} (the build of this zip) removed, a module pom's
 *       {@code coordinates} (its parent, groupId and artifactId) and the plugin's {@code library} (its dependency
 *       on the library) replaced; the repository pom's {@code <parent>}, {@code botmaker-plugin-parent}, found
 *       from the repository rather than beside the example in the umbrella, at another version only when the
 *       author names one;</li>
 *   <li>{@code gitignore}, stored without its dot because a jar's default excludes drop a {@code .gitignore}.</li>
 * </ul>
 * There is no plugin id to rename (2026-10-27): the plugin pom's {@code groupId:artifactId} is the plugin's identity.
 *
 * <p>Entries under {@value #MINIMAL} are the {@code --minimal} variant: a plugin class that declares nothing, its
 * one test, an empty library and a README. A minimal copy writes them in place of both modules' {@code src/} and
 * the README, and keeps the rest (the poms, the changelog, the icon, {@code DECLARE.md}); a full copy skips them.
 */
final class PluginTemplate {

    /** Where the build puts the archetype's {@code template} zip in this jar. */
    static final String RESOURCE = "/com/botmaker/cli/plugin-template.zip";

    /** The example's package. */
    static final String PACKAGE = "com.example.greetings";

    /** What the example's class names start with, each renamed to the plugin's own prefix. */
    static final String CLASS_PREFIX = "Example";

    /** The example's display name, as the literal it is spelled with. */
    static final String NAME = "\"Greeter\"";

    /** The example's library module; its plugin module is this and {@value #PLUGIN_SUFFIX}. */
    static final String LIBRARY = "greeter";

    /** What a plugin module's artifactId ends in ({@code NameCheck}). */
    static final String PLUGIN_SUFFIX = "-plugin";

    /** The zip's folder holding the {@code --minimal} variant's files, at the paths they take in the copy. */
    static final String MINIMAL = "minimal/";

    private static final String PACKAGE_PATH = PACKAGE.replace('.', '/') + "/";
    private static final String GITIGNORE = "gitignore";
    private static final String POM = "pom.xml";
    private static final String PLUGIN_DIR = LIBRARY + PLUGIN_SUFFIX + "/";
    private static final String LIBRARY_DIR = LIBRARY + "/";

    /** {@code ExampleTypes}, never the word {@code Example} in a sentence: the prefix followed by a capital. */
    private static final Pattern CLASS_NAME = Pattern.compile("\\b" + CLASS_PREFIX + "(?=[A-Z])");

    /** A marked region of a pom, with the indentation before it and the line break after it. */
    private static final Pattern REGION = Pattern.compile(
            "[ \\t]*<!-- botmaker plugin new: (\\w+) -->.*?<!-- /botmaker plugin new -->\\R", Pattern.DOTALL);

    /** A module's sources, which the {@code --minimal} variant replaces. */
    private static final Pattern MODULE_SOURCES = Pattern.compile("[^/]+/src/.*");

    /** The parent every plugin names, which pins the contract and the toolkit together. */
    static final String PARENT = PluginValidator.PARENT_ARTIFACT;

    /** The pom's {@code <parent>} element. */
    private static final Pattern PARENT_ELEMENT = Pattern.compile("<parent>.*?</parent>", Pattern.DOTALL);
    private static final Pattern PARENT_VERSION = Pattern.compile("(<version>)\\s*([^<]*?)\\s*(</version>)");
    private static final Pattern RELATIVE_PATH = Pattern.compile("<relativePath>[^<]*</relativePath>");

    /** The pom property naming the plugin class ({@code PluginPoms.PROPERTY}), with the class between. */
    private static final Pattern PLUGIN_CLASS = Pattern.compile(
            "(<botmaker\\.plugin>)\\s*([^<]*?)\\s*(</botmaker\\.plugin>)");

    /**
     * What the new plugin is called. {@code artifactId} is the repository's, and its pom's; the modules are
     * {@link #library()} and {@link #plugin()}. An empty parent version keeps the one the template carries, which is
     * the release this {@code botmaker} was built with. {@code classPrefix} replaces {@value #CLASS_PREFIX} in every
     * class name ({@code DiscordNotifier} makes {@code DiscordNotifierPlugin}).
     */
    record Answers(String groupId, String artifactId, String version, String javaPackage,
                   String pluginName, String classPrefix, boolean minimal, Optional<String> parentVersion) {
        Answers {
            // A folder, a pom's artifactId and a repository on GitHub are named by it.
            if (!NewPlugin.NAME.matcher(artifactId).matches()) {
                throw new IllegalArgumentException("not a repository name (letters, digits, '.', '_' and '-', the first"
                        + " a letter or a digit): " + artifactId);
            }
            if (!SourceVersion.isName(javaPackage)) {
                throw new IllegalArgumentException("not a Java package name: " + javaPackage);
            }
            // Written into string literals and a Javadoc comment, where a line break or `*/` breaks the compile.
            if (pluginName.chars().anyMatch(Character::isISOControl) || pluginName.contains("*/")) {
                throw new IllegalArgumentException("a plugin name holds no line break and no */: " + pluginName);
            }
            if (classPrefix.isEmpty() || !Character.isUpperCase(classPrefix.charAt(0))
                    || !SourceVersion.isIdentifier(classPrefix) || SourceVersion.isKeyword(classPrefix)) {
                throw new IllegalArgumentException("not a class name prefix (a Java name starting with a capital): "
                        + classPrefix);
            }
        }

        /** The library module's artifactId: the repository's, less a trailing {@value #PLUGIN_SUFFIX}. */
        String library() {
            return artifactId.endsWith(PLUGIN_SUFFIX) && artifactId.length() > PLUGIN_SUFFIX.length()
                    ? artifactId.substring(0, artifactId.length() - PLUGIN_SUFFIX.length()) : artifactId;
        }

        /** The plugin module's artifactId, the plugin's identity with {@link #moduleGroup()}. */
        String plugin() {
            return library() + PLUGIN_SUFFIX;
        }

        /** The modules' groupId, JitPack's for a module of the repository: {@code <groupId>.<artifactId>}. */
        String moduleGroup() {
            return groupId + "." + artifactId;
        }
    }

    /** The parent version the new plugin's pom names, the plugin class it declares, and its coordinate. */
    record Made(String parentVersion, String pluginClass, String coordinate) {
    }

    private PluginTemplate() {
    }

    /** The template this jar was built with. */
    static InputStream bundled() {
        InputStream zip = PluginTemplate.class.getResourceAsStream(RESOURCE);
        if (zip == null) {
            throw new IllegalStateException("this botmaker was built without " + RESOURCE);
        }
        return zip;
    }

    /** Writes the template into {@code target}, renamed by {@code answers}. */
    static Made write(InputStream template, Path target, Answers answers) throws IOException {
        String packagePath = answers.javaPackage().replace('.', '/') + "/";
        String parentVersion = null;
        String pluginClass = null;
        boolean library = false;
        for (Map.Entry<String, byte[]> entry : chosen(template, answers.minimal()).entrySet()) {
            String name = entry.getKey();
            byte[] bytes = entry.getValue();
            if (name.equals(GITIGNORE)) {
                name = "." + GITIGNORE;
            } else if (name.equals(POM)) {
                String pom = repositoryPom(text(bytes), answers);
                bytes = pom.getBytes(StandardCharsets.UTF_8);
                parentVersion = parentVersion(pom);
            } else if (name.equals(LIBRARY_DIR + POM)) {
                bytes = libraryPom(text(bytes), answers).getBytes(StandardCharsets.UTF_8);
                library = true;
            } else if (name.equals(PLUGIN_DIR + POM)) {
                String pom = pluginPom(text(bytes), answers);
                bytes = pom.getBytes(StandardCharsets.UTF_8);
                pluginClass = pluginClassOf(pom);
            } else if (name.endsWith(".java") || name.endsWith(".md")) {
                String text = text(bytes).replace(PACKAGE, answers.javaPackage())
                        .replace(NAME, javaString(answers.pluginName()));
                bytes = classNames(text, answers.classPrefix()).getBytes(StandardCharsets.UTF_8);
                name = classNames(name.replace(PACKAGE_PATH, packagePath), answers.classPrefix());
            }
            if (name.startsWith(PLUGIN_DIR)) {
                name = answers.plugin() + "/" + name.substring(PLUGIN_DIR.length());
            } else if (name.startsWith(LIBRARY_DIR)) {
                name = answers.library() + "/" + name.substring(LIBRARY_DIR.length());
            }
            Path file = target.resolve(name).normalize();
            if (!file.startsWith(target)) {
                throw new IllegalStateException("the template names a file outside the project: " + name);
            }
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
        }
        if (parentVersion == null) throw new IllegalStateException("not the example plugin's template: no " + POM);
        if (!library) throw new IllegalStateException("the template has no " + LIBRARY_DIR + POM);
        if (pluginClass == null) throw new IllegalStateException("the template has no " + PLUGIN_DIR + POM);
        return new Made(parentVersion, pluginClass, answers.moduleGroup() + ":" + answers.plugin());
    }

    /**
     * The zip's files the copy writes, by the path they take: for a full copy every file outside {@value #MINIMAL};
     * for a minimal one each {@value #MINIMAL} file in place of the modules' {@code src/} and of the file at its
     * path, beside the rest. Bytes, not text: the icon is a PNG.
     */
    private static Map<String, byte[]> chosen(InputStream template, boolean minimal) throws IOException {
        Map<String, byte[]> full = new LinkedHashMap<>();
        Map<String, byte[]> variant = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(template)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (name.startsWith(MINIMAL)) {
                    variant.put(name.substring(MINIMAL.length()), zip.readAllBytes());
                } else {
                    full.put(name, zip.readAllBytes());
                }
            }
        }
        if (!minimal) return full;
        if (variant.isEmpty()) throw new IllegalStateException("the template has no " + MINIMAL + " variant");
        Map<String, byte[]> out = new LinkedHashMap<>();
        full.forEach((name, bytes) -> {
            if (!MODULE_SOURCES.matcher(name).matches() && !variant.containsKey(name)) out.put(name, bytes);
        });
        out.putAll(variant);
        return out;
    }

    /** {@code text} with every {@code ExampleSomething} class name made {@code <prefix>Something}. */
    private static String classNames(String text, String prefix) {
        return CLASS_NAME.matcher(text).replaceAll(Matcher.quoteReplacement(prefix));
    }

    /** The repository's pom: the new coordinates and modules, without the template's own build, on its parent. */
    static String repositoryPom(String pom, Answers answers) {
        String modules = "    <modules>\n"
                + "        <module>" + xml(answers.library()) + "</module>\n"
                + "        <module>" + xml(answers.plugin()) + "</module>\n"
                + "    </modules>\n";
        String renamed = regions(POM, pom, Map.of(
                "coordinates", "    <groupId>" + xml(answers.groupId()) + "</groupId>\n"
                        + "    <artifactId>" + xml(answers.artifactId()) + "</artifactId>\n"
                        + "    <version>" + xml(answers.version()) + "</version>\n\n"
                        + "    <name>" + xml(answers.pluginName()) + " (repository)</name>\n",
                "modules", modules,
                "drop", ""));
        return parent(renamed, answers.parentVersion());
    }

    /** The library module's pom, on the repository's. */
    static String libraryPom(String pom, Answers answers) {
        return regions(LIBRARY_DIR + POM, pom, Map.of("coordinates",
                module(answers, answers.library(), answers.pluginName() + " (library)")));
    }

    /** The plugin module's pom, on the repository's, depending on the library and naming the renamed class. */
    static String pluginPom(String pom, Answers answers) {
        String library = "        <dependency>\n"
                + "            <groupId>${project.groupId}</groupId>\n"
                + "            <artifactId>" + xml(answers.library()) + "</artifactId>\n"
                + "            <version>${project.version}</version>\n"
                + "        </dependency>\n";
        return pluginClass(regions(PLUGIN_DIR + POM, pom, Map.of(
                "coordinates", module(answers, answers.plugin(), answers.pluginName()),
                "library", library)), answers);
    }

    /** A module's parent (the repository's pom), groupId, artifactId and name. */
    private static String module(Answers answers, String artifactId, String name) {
        return "    <parent>\n"
                + "        <groupId>" + xml(answers.groupId()) + "</groupId>\n"
                + "        <artifactId>" + xml(answers.artifactId()) + "</artifactId>\n"
                + "        <version>" + xml(answers.version()) + "</version>\n"
                + "    </parent>\n\n"
                + "    <groupId>" + xml(answers.moduleGroup()) + "</groupId>\n"
                + "    <artifactId>" + xml(artifactId) + "</artifactId>\n\n"
                + "    <name>" + xml(name) + "</name>\n";
    }

    /** {@code pom} with each marked region replaced by its entry of {@code replacements}, which must all be there. */
    private static String regions(String file, String pom, Map<String, String> replacements) {
        StringBuilder out = new StringBuilder();
        Matcher region = REGION.matcher(pom);
        Set<String> seen = new HashSet<>();
        while (region.find()) {
            String replacement = replacements.get(region.group(1));
            if (replacement == null) {
                throw new IllegalStateException("the template's " + file + " marks an unknown region: "
                        + region.group(1));
            }
            seen.add(region.group(1));
            region.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        region.appendTail(out);
        for (String wanted : replacements.keySet().stream().sorted().toList()) {
            if (!seen.contains(wanted)) {
                throw new IllegalStateException("the template's " + file + " has no region marked " + wanted);
            }
        }
        return out.toString();
    }

    /**
     * The pom with its {@code <parent>} found from the repository — the example's {@code relativePath} names the
     * umbrella's sibling, which a new plugin has not got — and at {@code version} when one is given.
     */
    private static String parent(String pom, Optional<String> version) {
        Matcher element = parentElement(pom);
        String parent = RELATIVE_PATH.matcher(element.group()).replaceFirst("<relativePath/>");
        if (version.isPresent()) {
            parent = PARENT_VERSION.matcher(parent)
                    .replaceFirst("$1" + Matcher.quoteReplacement(xml(version.get())) + "$3");
        }
        return pom.substring(0, element.start()) + parent + pom.substring(element.end());
    }

    private static String parentVersion(String pom) {
        Matcher version = PARENT_VERSION.matcher(parentElement(pom).group());
        if (!version.find()) throw new IllegalStateException("the template's <parent> names no version");
        return version.group(2);
    }

    /** The {@code <parent>} naming {@value #PARENT}; a template on any other is refused. */
    private static Matcher parentElement(String pom) {
        Matcher element = PARENT_ELEMENT.matcher(pom);
        if (!element.find() || !element.group().matches("(?s).*<artifactId>\\s*" + PARENT + "\\s*</artifactId>.*")) {
            throw new IllegalStateException("the template's pom names no " + PARENT + " <parent>");
        }
        return element;
    }

    /**
     * The pom with its one {@code botmaker.plugin} class moved into the new package and renamed by the new prefix,
     * as the sources are: the class a host constructs is the one the copy holds. The example's must be in
     * {@value #PACKAGE}, or the copy would name a class it does not have.
     */
    private static String pluginClass(String pom, Answers answers) {
        Matcher match = PLUGIN_CLASS.matcher(pom);
        if (!match.find()) throw new IllegalStateException("the template's pom sets no botmaker.plugin");
        String example = match.group(2);
        if (!example.startsWith(PACKAGE + ".")) {
            throw new IllegalStateException("the template's botmaker.plugin, " + example + ", is not in " + PACKAGE);
        }
        String renamed = answers.javaPackage() + classNames(example.substring(PACKAGE.length()), answers.classPrefix());
        String replaced = pom.substring(0, match.start()) + match.group(1) + renamed + match.group(3)
                + pom.substring(match.end());
        if (match.find()) throw new IllegalStateException("the template's pom sets botmaker.plugin twice");
        return replaced;
    }

    private static String pluginClassOf(String pom) {
        Matcher match = PLUGIN_CLASS.matcher(pom);
        if (!match.find()) throw new IllegalStateException("the template's pom sets no botmaker.plugin");
        return match.group(2);
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String javaString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String xml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
