// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

/**
 * The things asked of a plugin, in the order they are asked.
 *
 * <p><b>An enum rather than strings, and the reason is the whole point of this package.</b> Two programs in
 * two repositories report these: the author's {@code botmaker plugin validate} and the catalog's CI on a pull
 * request. A check named in one place and spelled differently in the other is a PR that fails for a
 * reason its author could not have seen coming, which is exactly what the gate exists to prevent. So the
 * name and the sentence live here, once, and both readers print what they are given.
 *
 * <p>The order is a dependency order, not a preference: nothing can be said about a plugin's palette until
 * it has loaded, and nothing can be said about anything until the classpath resolves. Every check is always
 * reported: one that a {@link Status#FAIL} before it makes meaningless is a {@link Status#SKIP} that says why.
 */
public enum Check {

    /** The classpath the plugin would be loaded from resolves, and every entry on it exists. */
    CLASSPATH("classpath", "The plugin's classpath resolves"),

    /**
     * Everything a plugin's classes link in the contract and bot-api exists in those this build carries, and they
     * supply every method its contract asks of them (2026-09-28): the check {@code PluginLoader} makes before
     * constructing a plugin, so a plugin built against another contract is refused here with the member named, as a
     * host would refuse it.
     */
    CONTRACT_LINKS("contract-links", "The plugin fits this contract: what it links exists, what it must supply is there"),

    /** {@code PluginLoader} constructs at least one plugin a pom on it declares. */
    LOADS("loads", "A pom declares a plugin, and it loads"),

    /**
     * Every pom naming a plugin names one a host loads — one declaring pom per jar, a {@code public final} direct
     * {@code DeclaredPlugin}, each coordinate once — and the plugin an entry is about is the one with its
     * coordinate. Was {@code id} until 2026-10-27, when the coordinate became a plugin's only identity.
     */
    DECLARED("declared", "Each plugin is declared once, by its own pom"),

    /**
     * Every holder class a plugin's declaration names builds through its constructor with no arguments and
     * answers without throwing, on every surface (2026-10-28). A host builds a holder only when it first asks for
     * that surface, so one that cannot be built is otherwise a toolbar or an overlay that silently never appears.
     */
    HOLDERS("holders", "Every holder the declaration names builds and answers"),

    /** {@code catalog().problems()} is empty and every entry names a real public member. */
    PALETTE("palette", "The palette catalog is clean and every entry resolves"),

    /**
     * Every declared type answers a class and a fresh value, no two plugins in the build declare one class,
     * and a component type takes its fresh value apart and puts it back — and every part its factory declares,
     * through {@code List}/{@code Map}/{@code Set}/{@code Deque}/{@code Map.Entry} to each leaf, is one a host
     * writes: a JDK literal, an enum, a functional interface, or a class some loaded plugin declares.
     *
     * <p>The id is still {@code value-types}: it is what a report prints and a CI job greps for, and the
     * question — is what this plugin says about its values sound — is the one it always asked.
     */
    TYPES("value-types", "Every declared type is sound and declared once"),

    /**
     * Every {@code ManagedValue} a plugin declares is one a host can write as
     * {@code public static T id() { return <expression>; }} (2026-09-27): a well-formed id, unique within the
     * plugin, a holder that is a simple class name, a value type some loaded plugin declares, and a first
     * value of that type that its declaration takes apart and puts back unchanged.
     */
    MANAGED("managed", "Every managed value is one a host can write"),

    /** {@code slotEditors()} builds, and every predicate answers without throwing. */
    EDITORS("editors", "Every slot editor builds and answers"),

    /**
     * Every type a judged plugin declares has a picker: it is an {@code EditableType}, or some plugin on the
     * classpath offers a slot editor that claims it (6f, 2026-09-27). Headless: {@code matches} only.
     */
    PICKERS("pickers", "Every declared type has a picker"),

    /**
     * The plugin's artifactId ends in {@code -plugin}: a library {@code <name>} and its plugin {@code <name>-plugin}
     * (2026-12-19, {@link NameCheck}).
     */
    NAME("name", "The plugin's artifactId ends in -plugin"),

    /**
     * {@code botmaker-studio-api} is {@code provided} or {@code compile}; {@code botmaker-plugin-toolkit} is
     * not {@code provided}.
     */
    POM_SCOPES("pom-scopes", "The plugin's dependency scopes are right"),

    /**
     * {@code botmaker-plugin-toolkit} is not declared {@code optional}; no other dependency is asked about.
     *
     * <p>Separate from {@link #POM_SCOPES} because it is a different word with a different reader:
     * {@code scope} says what is on the classpath while this jar builds and runs, {@code optional} says what
     * a <i>consumer</i> of this jar resolves. An {@code optional} toolkit is present in every test the
     * author runs and absent from the classpath a host loads the plugin onto, which is why this one has
     * shipped three times and is a check of its own rather than a clause in the previous one.
     */
    PLUGIN_DEPS("plugin-deps", "The toolkit is not declared optional"),

    /**
     * The plugin's own classpath entry carries {@code META-INF/botmaker/changelog.md} and {@code icon.png}, which
     * {@code botmaker-plugin-parent} copies from {@code CHANGELOG.md} and {@code icon.png} beside the pom
     * (2026-10-28). Only ever a {@link Status#WARN}: Studio shows a plugin without them, with no "what's new" in
     * its upgrade dialog and a default icon.
     */
    PLUGIN_FILES("plugin-files", "The plugin carries a changelog and an icon"),

    /**
     * Each element a bot can name of the plugin marked {@code @Deprecated(forRemoval = true)} has a {@code @Migrate}
     * rule in its sources, a body that is one, or is marked {@code @Migrate.Dropped} (2026-11-01). A failure since
     * 2026-12-16 ({@link MigrationCheck}): the release that deletes it would be too late to say.
     */
    MIGRATIONS("migrations", "Every element deprecated for removal says what replaces it, or is dropped"),

    /**
     * Nothing a bot could name in the plugin's last release is gone unless that release announced it, or the pom's
     * {@code botmaker.removed} lists it (2026-12-16, {@link RemovalCheck}).
     */
    REMOVALS("removals", "Nothing the last release offered is gone unannounced"),

    /**
     * Nothing a bot could name in the library the plugin's last release pinned is gone from the one it pins now, or
     * reshaped, unless the plugin carries a {@code @Migrate} rule for it or the pom's {@code botmaker.removed} lists it
     * (2026-12-19, {@link LibraryRemovalCheck}): the library is plain, so the plugin says what replaces its moves.
     */
    LIBRARY_REMOVALS("library-removals", "Nothing the library offered is gone without a rule in the plugin");

    private final String id;
    private final String title;

    Check(String id, String title) {
        this.id = id;
        this.title = title;
    }

    /** The stable name a report prints and a CI job greps for. Never change one of these. */
    public String id() {
        return id;
    }

    /** One line saying what passing means, phrased as the property that holds. */
    public String title() {
        return title;
    }
}
