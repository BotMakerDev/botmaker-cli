// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.publish.JitpackFiles;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What {@code botmaker plugin new <name> --owner <account>} writes, for a host with no command line: Studio's
 * <i>New plugin</i> (plan {@code 2026-12-19-plugin-project.md} phase 5). Every other answer takes the command's
 * default, derived from the name and the owner.
 */
public final class NewPlugin {

    /** A GitHub account name, as the command takes it. */
    private static final Pattern ACCOUNT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]*");
    /** A repository name: what the folder, the pom's artifactId and the modules are named after. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    /**
     * The plugin written.
     *
     * @param dir           the repository's folder, which a plugin project opens at
     * @param coordinate    the plugin module's {@code groupId:artifactId}, the plugin's identity
     * @param pluginClass   the class its pom names
     * @param parentVersion the {@code botmaker-plugin-parent} version its pom names
     */
    public record Made(Path dir, String coordinate, String pluginClass, String parentVersion) {
    }

    private NewPlugin() {
    }

    /**
     * The example plugin copied into {@code parentDir/name}, renamed for {@code owner}'s repository {@code name}, with
     * the cli's JitPack build.
     *
     * @throws IllegalArgumentException when the name or the owner is not one, or the folder exists
     */
    public static Made write(Path parentDir, String name, String owner) throws IOException {
        String repository = name == null ? "" : name.strip();
        String account = owner == null ? "" : owner.strip();
        if (!NAME.matcher(repository).matches()) {
            throw new IllegalArgumentException("A plugin's name is letters, digits, '-', '_' and '.', starting with a "
                    + "letter or a digit: " + (repository.isEmpty() ? "none given" : repository));
        }
        if (!ACCOUNT.matcher(account).matches()) {
            throw new IllegalArgumentException("The owner is a GitHub account name: "
                    + (account.isEmpty() ? "none given" : account));
        }
        Path target = parentDir.toAbsolutePath().normalize().resolve(repository);
        if (Files.exists(target)) throw new IllegalArgumentException(target + " already exists.");
        PluginTemplate.Answers answers = new PluginTemplate.Answers("com.github." + account, repository,
                "0.1.0-SNAPSHOT", "com.github." + PluginNewCommand.identifier(account) + "."
                        + PluginNewCommand.identifier(repository.replace("-", "")),
                PluginNewCommand.title(repository), PluginNewCommand.classPrefix(repository), false, Optional.empty());
        PluginTemplate.Made made;
        try (InputStream template = PluginTemplate.bundled()) {
            made = PluginTemplate.write(template, target, answers);
        }
        JitpackFiles.write(target, JitpackFiles.bundled());
        return new Made(target, made.coordinate(), made.pluginClass(), made.parentVersion());
    }
}
