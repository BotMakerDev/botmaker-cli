// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NewPlugin}: Studio's <i>New plugin</i>, the command's copy with its defaults (plugin project phase 5). */
class NewPluginTest {

    @Test
    void writesTheLibraryAndItsPluginUnderTheOwnersGroup(@TempDir Path dir) throws IOException {
        NewPlugin.Made made = NewPlugin.write(dir, "discord-notifier", "Acme-Org");

        assertEquals(dir.resolve("discord-notifier"), made.dir());
        assertEquals("com.github.Acme-Org.discord-notifier:discord-notifier-plugin", made.coordinate());
        assertTrue(made.pluginClass().startsWith("com.github.acme_org.discordnotifier."), made.pluginClass());
        assertTrue(made.pluginClass().endsWith(".DiscordNotifierPlugin"), made.pluginClass());
        String pom = Files.readString(made.dir().resolve("pom.xml"));
        assertTrue(pom.contains("<module>discord-notifier</module>"), pom);
        assertTrue(pom.contains("<module>discord-notifier-plugin</module>"), pom);
        assertTrue(Files.isRegularFile(made.dir().resolve("discord-notifier/pom.xml")));
        assertTrue(Files.isRegularFile(made.dir().resolve("discord-notifier-plugin/pom.xml")));
        assertTrue(Files.isRegularFile(made.dir().resolve("jitpack.yml")));
    }

    @Test
    void refusesANameOrOwnerThatIsNoneAndAFolderThatExists(@TempDir Path dir) throws IOException {
        assertThrows(IllegalArgumentException.class, () -> NewPlugin.write(dir, "", "acme"));
        assertThrows(IllegalArgumentException.class, () -> NewPlugin.write(dir, "../up", "acme"));
        assertThrows(IllegalArgumentException.class, () -> NewPlugin.write(dir, "demo", "no such/owner"));
        Files.createDirectory(dir.resolve("demo"));
        IllegalArgumentException taken = assertThrows(IllegalArgumentException.class,
                () -> NewPlugin.write(dir, "demo", "acme"));
        assertTrue(taken.getMessage().contains("already exists"), taken.getMessage());
    }
}
