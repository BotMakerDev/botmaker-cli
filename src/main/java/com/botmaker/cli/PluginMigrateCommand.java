// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.migrate.MigrationEdits;
import com.botmaker.cli.project.PluginModules;
import com.botmaker.cli.validate.Owed;
import com.botmaker.cli.validate.PluginSubject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Parameters;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * {@code botmaker plugin migrate} (2026-12-16) — what the plugin owes the bots built on it, and, on a terminal, each open
 * element settled in turn. A front end: the list is {@link Owed}'s and every edit {@link MigrationEdits}'.
 */
@Command(name = "migrate",
        header = "List what the plugin owes the bots built on it, and write it.",
        description = "Builds the plugin, then lists each element deprecated for removal or gone since the last"
                + " release, with how it stands. On a terminal it offers, for each open one, to write its @Migrate"
                + " rule's skeleton, to drop it with @Migrate.Dropped, or to put back a member removed too early."
                + " Exit 1 while one stays open.",
        mixinStandardHelpOptions = true)
final class PluginMigrateCommand implements Callable<Integer> {

    @ParentCommand
    private PluginCommand parent;

    @Parameters(index = "0", arity = "0..1", paramLabel = "<dir>",
            description = "The plugin project. Default: the working directory")
    private String dirArgument;

    @Option(names = "--list", description = "Only list, even on a terminal.")
    private boolean listOnly;

    /** The last release's sources, read at the first restore. */
    private Map<String, String> last;

    /** Whether a restore was kept. */
    private boolean restored;

    /** Asks one question and gives the line typed, {@code null} at its end. */
    private final UnaryOperator<String> terminal;

    /** Whether the project in a folder compiles. */
    private final Predicate<Path> compiles;

    PluginMigrateCommand() {
        this.terminal = question -> System.console().readLine("%s", question);
        this.compiles = this::compilesWithMaven;
    }

    /** A test's: its answers for the terminal's, its compiler for Maven. */
    PluginMigrateCommand(UnaryOperator<String> terminal, Predicate<Path> compiles) {
        this.terminal = terminal;
        this.compiles = compiles;
    }

    @Override
    public Integer call() throws IOException {
        Console console = parent.main().console();
        Path dir = Path.of(dirArgument != null ? dirArgument : ".").toAbsolutePath().normalize();
        PluginSubject subject = parent.main().subjects().fromDirectory(dir, true);
        Owed owed = Owed.of(subject);
        owed.notes().forEach(console::warn);
        if (owed.items().isEmpty()) {
            console.out(owed.notes().isEmpty() ? "Nothing is deprecated for removal or gone since the last release."
                    : "Nothing is deprecated for removal; what is gone since the last release is unknown (above).");
            return 0;
        }
        for (Owed.Item item : owed.items()) {
            console.out((item.gone() && !item.changed() ? "gone  " : "      ") + display(item) + ": "
                    + item.state().label()
                    + (item.why().isEmpty() ? "" : " — " + item.why()));
        }
        if (!owed.anyOpen()) return 0;
        // Since Java 22 a console exists under a pipe too: only a terminal is asked.
        java.io.Console terminal = System.console();
        boolean ask = !listOnly && terminal != null && terminal.isTerminal();
        if (!ask) {
            console.out("");
            console.out(owed.items().stream().filter(Owed.Item::open).count() + " element(s) open. Run"
                    + " `botmaker plugin migrate` on a terminal to settle them.");
            return 1;
        }
        return settle(console, dir, owed);
    }

    /** {@code a.Api#old(String)}, and how it changed when it is still there in another form. */
    private static String display(Owed.Item item) {
        return item.display() + (item.changed() ? " " + item.change() : "");
    }

    /** Asks about each open element; exit 1 when one is left. */
    int settle(Console console, Path dir, Owed owed) throws IOException {
        // The plugin's own module, as the subject was read; the build stays the given folder's, its library with it.
        Path root = PluginModules.local(dir).resolve("src/main/java");
        int left = 0;
        for (Owed.Item item : owed.items()) {
            if (!item.open()) continue;
            console.out("");
            console.out(display(item) + " — " + item.why());
            if (item.gone() && !item.restorable()) {
                console.out(item.changed() ? "  It cannot be put back here: write it as it was by hand, and give its new"
                        + " form another name."
                        : "  It cannot be put back here: bring it back by hand, deprecated, or list it in the pom's"
                        + " <botmaker.removed>.");
                left++;
                continue;
            }
            String choice = choice(item.gone() ? "  [r]estore it deprecated, or [l]eave it? "
                    : item.rule() != null ? "  [w]rite its rule, [d]rop it, or [l]eave it? "
                    : "  [d]rop it, or [l]eave it (no declaration was read to write its rule from)? ");
            try {
                if (!settled(console, dir, root, owed, item, choice)) left++;
            } catch (IOException e) {
                console.warn("  " + e.getMessage());
                left++;
            }
        }
        if (restored) {
            console.out("");
            console.out("Run `botmaker plugin migrate` again to write a rule for, or drop, what was put back.");
        }
        return left == 0 ? 0 : 1;
    }

    /** Does what {@code choice} says to {@code item}; whether it is no longer open. A restore leaves it open. */
    private boolean settled(Console console, Path dir, Path root, Owed owed, Owed.Item item, String choice)
            throws IOException {
        switch (choice) {
            case "w" -> {
                if (item.gone() || item.rule() == null) return false;
                Path file = MigrationEdits.writeRule(root, owed.pluginClass(), item);
                console.out("  Rule added to " + dir.relativize(file) + ": write its body, what a use becomes.");
                return true;
            }
            case "d" -> {
                if (item.gone()) return false;
                String why = line("  Why does nothing replace it? ");
                Path file = MigrationEdits.drop(root, item, why.isEmpty() ? "nothing replaces it" : why);
                console.out("  Dropped in " + dir.relativize(file) + ".");
                return true;
            }
            case "r" -> {
                if (!item.gone()) return false;
                if (last == null) last = owed.lastSources();
                console.step("Compiling…");
                MigrationEdits.Restored done = MigrationEdits.restore(root, item, last, () -> compiles.test(dir));
                if (done.kept()) {
                    restored = true;
                    console.out("  Put back deprecated in " + dir.relativize(done.file()) + ".");
                } else {
                    console.warn("  Not put back: " + done.why());
                }
                return false;
            }
            default -> {
                return false;
            }
        }
    }

    private boolean compilesWithMaven(Path dir) {
        try {
            return parent.main().mvn().run(dir, "-q", "-DskipTests", "compile").ok();
        } catch (IOException e) {
            return false;
        }
    }

    /** A line typed on the terminal, stripped; empty at its end. */
    private String line(String question) {
        String line = terminal.apply(question);
        return line == null ? "" : line.strip();
    }

    /** The first letter typed, in lower case; empty for none. */
    private String choice(String question) {
        String line = line(question);
        return line.isEmpty() ? "" : line.substring(0, 1).toLowerCase(Locale.ROOT);
    }
}
