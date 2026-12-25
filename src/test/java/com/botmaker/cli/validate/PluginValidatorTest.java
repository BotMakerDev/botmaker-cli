// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.plugin.host.PluginCoordinate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The checks, against plugins compiled here.
 *
 * <p><b>The fixtures are compiled rather than mocked, and that is the point of the file.</b> Every failure
 * these checks exist to catch is a failure of a real classloader over real bytecode — a pom naming a class
 * that is not there, a catalogued member that was renamed, two plugins declaring one class.
 * A mock {@code StudioPlugin} would pass through the same code and prove none of it, because it would never
 * have been loaded by {@code PluginLoader} in the first place.
 */
class PluginValidatorTest {

    // ------------------------------------------------------------------------------------------------
    // fixtures
    // ------------------------------------------------------------------------------------------------

    /**
     * The good case: one catalogued facade with one hidden member, one declared type that is also a component
     * type. Its pom (written by {@link #declare}) is {@code com.example:good}.
     *
     * <p>{@code Greeting} has no {@code equals}, on purpose: most classes a plugin writes have none, and the
     * round trip compares parts so that such a type still passes.
     */
    private static final String GOOD_PLUGIN = """
            package p;
            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.PaletteHolder;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.TypeHolder;
            import com.botmaker.plugin.api.ValueHolder;
            import com.botmaker.plugin.api.catalog.Category;
            import com.botmaker.plugin.api.palette.PaletteSteps;
            import com.botmaker.plugin.api.value.Ref;
            import com.botmaker.plugin.api.slot.ValueContext;
            import com.botmaker.plugin.api.source.ManagedValue;
            import com.botmaker.plugin.api.value.ComponentType;
            import com.botmaker.plugin.api.value.EditableType;
            import com.botmaker.plugin.api.value.PluginType;
            import java.util.List;
            public final class GoodPlugin extends DeclaredPlugin {
                public GoodPlugin() {
                    super(StudioPlugin.declare()
                            .palette(Palette.class)
                            .types(Types.class).values(Values.class));
                }
                public static final class Palette implements PaletteHolder {
                    @Override public PaletteSteps palette() {
                        return PaletteSteps.of().offer(Api.class, Category.of("util", "Good"), "*", "")
                                .hidden((Ref.Of1<String, String>) Api::helper);
                    }
                }
                public static final class Types implements TypeHolder {
                    @Override public List<PluginType<?>> types() { return declaredTypes(); }
                }
                public static final class Values implements ValueHolder {
                    @Override public List<ManagedValue<?>> values() { return declaredValues(); }
                }
                public static List<ManagedValue<?>> declaredValues() { return List.of(); }
                public static List<PluginType<?>> declaredTypes() { return List.of(new GreetingType()); }

                public static final class Greeting {
                    final String who;
                    final int times;
                    public Greeting(String who, int times) { this.who = who; this.times = times; }
                }

                public static final class GreetingType implements EditableType<Greeting>, ComponentType<Greeting> {
                    @Override public Class<Greeting> type() { return Greeting.class; }
                    @Override public Greeting fresh() { return new Greeting("world", 1); }
                    @Override public javafx.scene.Node editor(ValueContext ctx) { return null; }
                    @Override public List<Class<?>> componentTypes() { return List.of(String.class, int.class); }
                    @Override public List<Object> components(Greeting g) { return List.of(g.who, g.times); }
                    @Override public Greeting build(List<Object> parts) {
                        return new Greeting((String) parts.get(0), (Integer) parts.get(1));
                    }
                }
            }
            """;

    /** A second plugin declaring the good plugin's own class, which a host cannot load beside it. */
    private static final String OTHER_PLUGIN = """
            package p;
            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.TypeHolder;
            import com.botmaker.plugin.api.value.PluginType;
            import java.util.List;
            public final class OtherPlugin extends DeclaredPlugin {
                public OtherPlugin() {
                    super(StudioPlugin.declare().types(Types.class));
                }
                public static final class Types implements TypeHolder {
                    @Override public List<PluginType<?>> types() { return List.of(new GoodPlugin.GreetingType()); }
                }
            }
            """;

    private static final String GOOD_API = """
            package p;
            public final class Api {
                public static String greet(String who) { return "Hello, " + who; }
                public static String helper(String who) { return who; }
            }
            """;

    private static final String GOOD_POM = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId><artifactId>good-plugin</artifactId><version>0.1.0</version>
                <dependencies>
                    <dependency>
                        <groupId>com.github.BotMakerDev</groupId>
                        <artifactId>botmaker-studio-api</artifactId>
                        <version>main-SNAPSHOT</version>
                        <scope>provided</scope>
                    </dependency>
                    <dependency>
                        <groupId>com.github.BotMakerDev</groupId>
                        <artifactId>botmaker-plugin-toolkit</artifactId>
                        <version>main-SNAPSHOT</version>
                    </dependency>
                </dependencies>
            </project>
            """;

    // ------------------------------------------------------------------------------------------------
    // the good case
    // ------------------------------------------------------------------------------------------------

    @Test
    void a_well_formed_plugin_passes(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM);
        List<CheckResult> results = PluginValidator.validate(subject);
        assertTrue(PluginValidator.passed(results), () -> render(results));
    }

    /**
     * All of them, always, whatever happened. A report that shrinks when things go wrong leaves the reader
     * unable to tell a check that passed from one that never ran — which is why {@link Status#SKIP} exists
     * at all rather than a check simply being absent.
     */
    @Test
    void every_check_is_reported_even_when_the_first_one_fails() {
        List<CheckResult> results = PluginValidator.validate(
                PluginSubject.local(List.of(), null));
        assertEquals(List.of(Check.values()), results.stream().map(CheckResult::check).toList());
        assertTrue(results.getFirst().failed());
        // POM_SCOPES and PLUGIN_DEPS still run — both read a file and need nothing loaded, so a broken
        // classpath is no reason to leave the author's likeliest mistakes unmentioned.
        assertEquals(Status.SKIP, result(results, Check.POM_SCOPES).status());
        assertEquals(Status.SKIP, result(results, Check.PLUGIN_DEPS).status());
        assertEquals(Status.SKIP, last(results).status());
    }

    // ------------------------------------------------------------------------------------------------
    // loading
    // ------------------------------------------------------------------------------------------------

    /**
     * A plugin compiled against a contract with a member this one lacks — the state of a plugin built for a
     * newer Studio — fails {@code contract-links} naming the member, and does not load, as in a host.
     */
    @Test
    void a_plugin_built_for_a_newer_contract_fails_contract_links(@TempDir Path dir) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assumeTrue(javac != null, "no javac in this JRE");
        Path stubSource = Files.createDirectories(dir.resolve("stub/src/com/botmaker/plugin/api"))
                .resolve("StudioPlugin.java");
        Files.writeString(stubSource, "package com.botmaker.plugin.api;"
                + " public interface StudioPlugin { String id(); default void newer() {} }");
        Path stub = Files.createDirectories(dir.resolve("stub/classes"));
        assertEquals(0, javac.run(null, null, null, "-d", stub.toString(), stubSource.toString()));

        Path pluginSource = Files.createDirectories(dir.resolve("src/p")).resolve("Newer.java");
        Files.writeString(pluginSource, "package p; public final class Newer implements"
                + " com.botmaker.plugin.api.StudioPlugin { public String id() { newer(); return \"test.newer\"; } }");
        Path classes = Files.createDirectories(dir.resolve("classes"));
        assertEquals(0, javac.run(null, null, null, "-cp", stub.toString(), "-d", classes.toString(),
                pluginSource.toString()));
        declare(classes, "p.Newer");

        List<CheckResult> results = PluginValidator.validate(PluginSubject.local(List.of(classes), null));

        CheckResult links = result(results, Check.CONTRACT_LINKS);
        assertEquals(Status.FAIL, links.status());
        assertEquals(List.of("classes: built for a different Studio: it uses StudioPlugin.newer(…),"
                + " which this Studio has not got"), links.detail());
        assertEquals(Status.FAIL, result(results, Check.LOADS).status());
    }

    @Test
    void a_classpath_entry_that_does_not_exist_fails_the_first_check(@TempDir Path dir) {
        List<CheckResult> results = PluginValidator.validate(
                PluginSubject.local(List.of(dir.resolve("nope")), null));
        assertEquals(Status.FAIL, result(results, Check.CLASSPATH).status());
        assertEquals(Status.SKIP, result(results, Check.LOADS).status());
    }

    /**
     * The single most likely first-run failure, and the one whose message has to name the file: a plugin
     * that compiles, packages and contributes nothing, because its pom names no class (2026-10-27).
     */
    @Test
    void a_build_whose_pom_names_no_class_fails_the_loads_check(@TempDir Path dir) throws IOException {
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API);
        // deliberately no declaring pom
        List<CheckResult> results = PluginValidator.validate(
                PluginSubject.local(List.of(classes), null));
        CheckResult loads = result(results, Check.LOADS);
        assertEquals(Status.FAIL, loads.status());
        assertTrue(loads.detail().stream().anyMatch(d -> d.startsWith("no botmaker.plugin in pom.xml")), loads::toString);
        assertTrue(loads.detail().stream().anyMatch(d -> d.contains("`botmaker plugin declare`")),
                "offers declare for the one class: " + loads);
        assertTrue(loads.detail().stream().anyMatch(d -> d.endsWith("<botmaker.plugin>p.GoodPlugin</botmaker.plugin>")),
                "names the property to write: " + loads);
        for (Check check : List.of(Check.DECLARED, Check.PALETTE, Check.TYPES, Check.EDITORS)) {
            assertEquals(Status.SKIP, result(results, check).status(), check::name);
        }
    }

    /** A constructor that throws is said with its own message, not as "nothing found". */
    @Test
    void a_plugin_whose_constructor_throws_fails_the_loads_check_with_its_cause(@TempDir Path dir) throws IOException {
        Path classes = compile(dir, GOOD_PLUGIN.replace("super(StudioPlugin.declare()", "super(boom()").replace(
                "public static List<PluginType<?>> declaredTypes() {",
                "static com.botmaker.plugin.api.PluginDeclaration boom() {"
                        + " throw new IllegalStateException(\"no editor for Greeting\"); }"
                        + " public static List<PluginType<?>> declaredTypes() {"),
                GOOD_API);
        List<Path> classpath = declare(classes, "p.GoodPlugin");
        CheckResult loads = result(PluginValidator.validate(PluginSubject.local(classpath, null)), Check.LOADS);
        assertEquals(Status.FAIL, loads.status());
        assertTrue(loads.detail().stream().anyMatch(d -> d.contains("no editor for Greeting")), loads::toString);
    }

    // ------------------------------------------------------------------------------------------------
    // declared
    // ------------------------------------------------------------------------------------------------

    @Test
    void a_plugin_is_named_by_its_poms_coordinate(@TempDir Path dir) throws IOException {
        CheckResult declared = result(PluginValidator.validate(subject(dir, GOOD_POM)), Check.DECLARED);
        assertEquals(Status.PASS, declared.status(), declared::toString);
        assertTrue(declared.detail().getFirst().contains("com.example:good (GoodPlugin, p.GoodPlugin)"),
                declared.detail()::toString);
    }

    /** A second jar whose pom names a class that is no plugin is left out by a host; the check says so. */
    @Test
    void a_pom_naming_a_class_that_is_no_plugin_fails_even_beside_one_that_loads(@TempDir Path dir)
            throws IOException {
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API);
        List<Path> classpath = declare(classes, "p.GoodPlugin", "p.Api");
        CheckResult declared = result(PluginValidator.validate(PluginSubject.local(classpath, null)), Check.DECLARED);
        assertEquals(Status.FAIL, declared.status());
        assertTrue(declared.detail().getFirst().contains("p.Api does not extend DeclaredPlugin"),
                declared.detail()::toString);
    }

    /** An entry is about its repository's coordinate: a jar whose pom says another is not its plugin. */
    @Test
    void a_jar_declaring_another_coordinate_than_its_entry_fails(@TempDir Path dir) throws IOException {
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API);
        PluginSubject subject = PluginSubject.local(declare(classes, "p.GoodPlugin"), null)
                .about(new PluginCoordinate("com.github.somedev", "good"));
        CheckResult declared = result(PluginValidator.validate(subject), Check.DECLARED);
        assertEquals(Status.FAIL, declared.status());
        assertTrue(declared.detail().getFirst().contains("no plugin on the classpath is com.github.somedev:good"),
                declared.detail()::toString);

        PluginSubject cased = subject.about(new PluginCoordinate("COM.EXAMPLE", "good"));
        assertEquals(Status.PASS, result(PluginValidator.validate(cased), Check.DECLARED).status(),
                "a GitHub owner is one account however it is cased");
    }

    // ------------------------------------------------------------------------------------------------
    // holders and files
    // ------------------------------------------------------------------------------------------------

    @Test
    void every_surface_of_the_good_plugin_answers(@TempDir Path dir) throws IOException {
        CheckResult holders = result(PluginValidator.validate(subject(dir, GOOD_POM)), Check.HOLDERS);
        assertEquals(Status.PASS, holders.status(), holders::toString);
    }

    /** A host builds a holder only when it first asks, so one it cannot build is said here, by name. */
    @Test
    void a_holder_with_no_constructor_taking_nothing_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM, GOOD_PLUGIN.replace(
                "public static final class Palette implements PaletteHolder {",
                "public static final class Palette implements PaletteHolder { public Palette(int size) { }"),
                GOOD_API);
        CheckResult holders = result(PluginValidator.validate(subject), Check.HOLDERS);
        assertEquals(Status.FAIL, holders.status());
        assertTrue(holders.detail().getFirst().contains(
                "p.GoodPlugin .palette: p.GoodPlugin$Palette needs a constructor with no arguments"),
                holders.detail()::toString);
    }

    /**
     * A holder that links JavaFX cannot be built on the cli's classpath, and the contract wraps that
     * LinkageError in its own exception ("… could not be loaded"): the cause chain still says JavaFX, so the
     * surface is not asked rather than blamed (the SDK v1.10.0's editors, overlay and run overlay,
     * 2026-11-10). This test's classpath has JavaFX, so the helper is what is tested.
     */
    @Test
    void a_wrapped_javafx_linkage_error_is_told_by_its_cause() {
        assertTrue(Asked.linksJavaFx(new IllegalStateException("p.Holder could not be loaded",
                new NoClassDefFoundError("javafx/scene/Node"))));
        assertFalse(Asked.linksJavaFx(new IllegalStateException("p.Holder could not be loaded",
                new NoClassDefFoundError("com/example/Missing"))));
    }

    /** Types that link JavaFX are unknown where there is none, so neither check that reads them blames the plugin. */
    @Test
    void types_that_link_javafx_are_not_asked_without_it(@TempDir Path dir) throws IOException {
        for (Map.Entry<String, Status> missing : Map.of("javafx/scene/Node", Status.SKIP,
                "com/example/Missing", Status.FAIL).entrySet()) {
            PluginSubject subject = subject(Files.createTempDirectory(dir, "types"), GOOD_POM,
                    managing(method("GREETING") + ".in(GreetingValue.Holder.VALUES)"
                            + ".holds(Greeting.class, new Greeting(\"a\", 1)).because(\"why\")").replace(TYPES, TYPES
                            + " if (true) throw new NoClassDefFoundError(\"" + missing.getKey() + "\");"), GOOD_API);
            List<CheckResult> results = PluginValidator.validate(subject, false);
            assertEquals(missing.getValue(), result(results, Check.TYPES).status(), results::toString);
            assertEquals(missing.getValue(), result(results, Check.MANAGED).status(), results::toString);
        }
    }

    /** The parts a plugin's sets of classes would answer for are unknown then, so TYPES cannot be judged either. */
    @Test
    void managed_values_that_link_javafx_are_not_asked_without_it(@TempDir Path dir) throws IOException {
        String wrapped = NO_VALUES.replace("return", "if (true) throw new IllegalStateException(\"could not be"
                + " loaded\", new NoClassDefFoundError(\"javafx/scene/Node\")); return");
        List<CheckResult> results = PluginValidator.validate(
                subject(dir, GOOD_POM, GOOD_PLUGIN.replace(NO_VALUES, wrapped), GOOD_API), false);
        assertEquals(Status.SKIP, result(results, Check.TYPES).status(), results::toString);
        assertEquals(Status.SKIP, result(results, Check.MANAGED).status(), results::toString);
    }

    @Test
    void a_plugin_without_a_changelog_or_an_icon_is_warned_and_passes(@TempDir Path dir) throws IOException {
        List<CheckResult> results = PluginValidator.validate(subject(dir, GOOD_POM));
        CheckResult files = result(results, Check.PLUGIN_FILES);
        assertEquals(Status.WARN, files.status());
        assertTrue(files.detail().get(0).startsWith("no changelog"), files.detail()::toString);
        assertTrue(files.detail().get(1).startsWith("no icon"), files.detail()::toString);
        assertTrue(PluginValidator.passed(results), "a warning is never a failure");
    }

    @Test
    void a_plugin_carrying_both_passes_the_files_check(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM);
        Path own = subject.classpath().getFirst();
        Files.createDirectories(own.resolve("META-INF/botmaker"));
        Files.writeString(own.resolve(PluginValidator.CHANGELOG_ENTRY), "# Changelog\n");
        Files.write(own.resolve(PluginValidator.ICON_ENTRY), new byte[]{1});
        assertEquals(Status.PASS, result(PluginValidator.validate(subject), Check.PLUGIN_FILES).status());
    }

    // ------------------------------------------------------------------------------------------------
    // migrations
    // ------------------------------------------------------------------------------------------------

    /**
     * {@link #GOOD_API} with a static method, an instance method, a constructor and a field deprecated for removal,
     * none with a body a bot could hold in its place.
     */
    private static final String DEPRECATING_API = GOOD_API.replace("public final class Api {", """
            public final class Api {
                private static String said(String who) { return who; }
                @Deprecated(forRemoval = true) public static String old(String who) { return said(who); }
                @Deprecated(forRemoval = true) public Api twice(int times, java.util.List<String> names) { said("a"); return this; }
                @Deprecated(forRemoval = true) public Api(String name) { }
                public Api() { }
                @Deprecated(forRemoval = true) public static final String NAME = "n";
            """);

    private static final String ALL_RULES = """
            package p;
            import com.botmaker.plugin.api.meta.Migrate;
            import java.util.List;
            public final class Migrations {
                @Migrate(Api.class) static String old(String who) { return Api.greet(who); }
                @Migrate(Api.class) static Api twice(@Migrate.Self Api self, int times, List<String> names) { return self; }
                @Migrate(value = Api.class, kind = Migrate.Kind.CONSTRUCTOR) static Api api(String name) { return new Api(); }
                @Migrate(value = Api.class, kind = Migrate.Kind.FIELD) static String NAME() { return "n"; }
            }
            """;

    @Test
    void a_plugin_deprecating_nothing_passes_the_migrations_check(@TempDir Path dir) throws IOException {
        CheckResult migrations = result(PluginValidator.validate(subject(dir, GOOD_POM)), Check.MIGRATIONS);
        assertEquals(Status.PASS, migrations.status(), migrations::toString);
    }

    /** Found only when the next release deletes it would be too late (2026-12-16). */
    @Test
    void an_element_deprecated_for_removal_with_no_rule_fails(@TempDir Path dir) throws IOException {
        List<CheckResult> results = PluginValidator.validate(apart(dir, DEPRECATING_API));
        CheckResult migrations = result(results, Check.MIGRATIONS);
        assertEquals(Status.FAIL, migrations.status(), migrations::toString);
        assertEquals(4, migrations.detail().size(), migrations.detail()::toString);
        assertTrue(migrations.detail().stream().anyMatch(line -> line.startsWith("p.Api#old(String) is deprecated"
                + " for removal with no @Migrate rule, and its own body cannot stand for one: it names said, which is"
                + " not public. Write @Migrate(value=Api.class) static String old(String who){ }")
                && line.contains("@Migrate.Dropped(\"why\")")), migrations.detail()::toString);
    }

    /** The plugin's own half is no bot's to name: nothing there owes a rule. */
    @Test
    void an_element_of_the_plugins_own_package_owes_no_rule(@TempDir Path dir) throws IOException {
        CheckResult migrations = result(PluginValidator.validate(subject(dir, GOOD_POM, GOOD_PLUGIN, DEPRECATING_API)),
                Check.MIGRATIONS);
        assertEquals(Status.PASS, migrations.status(), migrations::toString);
        assertEquals("nothing is deprecated for removal", migrations.detail().getFirst());
    }

    /** A type no value is ever of is covered by its static members: {@code TextButton.of} is all a bot wrote of it. */
    @Test
    void a_type_of_static_members_each_covered_needs_no_rule(@TempDir Path dir) throws IOException {
        String holder = """
                package p;
                @Deprecated(forRemoval = true)
                public final class Old {
                    private Old() { }
                    public static String of(String who) { return Api.greet(who); }
                }
                """;
        CheckResult migrations = result(PluginValidator.validate(apart(dir, GOOD_API, holder)), Check.MIGRATIONS);
        assertEquals(Status.PASS, migrations.status(), migrations::toString);
        String made = holder.replace("public static String of", "public static Old made() { return null; }\n"
                + "    public static String of");
        CheckResult open = result(PluginValidator.validate(apart(dir.resolve("made"), GOOD_API, made)),
                Check.MIGRATIONS);
        assertEquals(Status.FAIL, open.status(), open::toString);
        assertTrue(open.detail().getFirst().startsWith("p.Old is deprecated for removal"), open::toString);

        // A value of it made elsewhere has methods a bot calls; a type of nothing visible covers nothing.
        String instance = holder.replace("public static String of", "public String said() { return \"\"; }\n"
                + "    public static String of");
        CheckResult held = result(PluginValidator.validate(apart(dir.resolve("held"), GOOD_API, instance)),
                Check.MIGRATIONS);
        assertEquals(Status.FAIL, held.status(), held::toString);
        String empty = """
                package p;
                @Deprecated(forRemoval = true)
                public final class Old { private Old() { } }
                """;
        CheckResult bare = result(PluginValidator.validate(apart(dir.resolve("empty"), GOOD_API, empty)),
                Check.MIGRATIONS);
        assertEquals(Status.FAIL, bare.status(), bare::toString);
    }

    /** An element whose body a bot can hold needs no rule repeating it (2026-12-16). */
    @Test
    void an_element_whose_own_body_says_what_replaces_it_needs_no_rule(@TempDir Path dir) throws IOException {
        String api = GOOD_API.replace("public final class Api {", """
                public final class Api {
                    public Api() { }
                    public Api(int times, String name) { }
                    public Api named(String... names) { return this; }
                    public static final String NAME = "n";
                    @Deprecated(forRemoval = true) public Api(String name) { this(1, name); }
                    @Deprecated(forRemoval = true) public static String old(String who) { return Api.greet(who); }
                    @Deprecated(forRemoval = true) public Api called(String... names) { return named(names); }
                    @Deprecated(forRemoval = true) public static final String CALLED = NAME;
                """);
        CheckResult migrations = result(PluginValidator.validate(apart(dir, api)),
                Check.MIGRATIONS);
        assertEquals(Status.PASS, migrations.status(), migrations::toString);
        assertTrue(migrations.detail().getFirst().startsWith("4 element(s)"), migrations.detail()::toString);
    }

    /** A rule names its owner as far as it writes it: {@code A.Item}'s is not {@code B.Item}'s. */
    @Test
    void a_rule_covers_the_nested_type_it_names_and_no_other_of_that_name(@TempDir Path dir) throws IOException {
        String holder = """
                package p;
                public final class A {
                    private A() { }
                    public static class Item {
                        private static String said(String who) { return who; }
                        @Deprecated(forRemoval = true) public static String old(String who) { return said(who); }
                    }
                }
                """;
        String rule = """
                package p;
                import com.botmaker.plugin.api.meta.Migrate;
                public final class Migrations {
                    @Migrate(A.Item.class) static String old(String who) { return who; }
                    // more
                }
                """;
        String other = holder.replace("class A ", "class B ").replace("private A()", "private B()");
        CheckResult one = result(PluginValidator.validate(apart(dir, GOOD_API, holder, other, rule)),
                Check.MIGRATIONS);
        assertEquals(Status.FAIL, one.status(), one::toString);
        assertEquals(1, one.detail().size(), one.detail()::toString);
        assertTrue(one.detail().getFirst().startsWith("p.B.Item#old(String)"), one.detail()::toString);

        CheckResult both = result(PluginValidator.validate(apart(dir.resolve("both"), GOOD_API, holder, other,
                rule.replace("// more", "@Migrate(name = \"p.B$Item\") static String old(@Migrate.Self Api self,"
                        + " java.lang.String who) { return who; }"))), Check.MIGRATIONS);
        assertEquals(Status.PASS, both.status(), both.detail()::toString);
    }

    @Test
    void a_rule_for_each_deprecated_element_passes(@TempDir Path dir) throws IOException {
        CheckResult migrations = result(PluginValidator.validate(
                apart(dir, DEPRECATING_API, ALL_RULES)), Check.MIGRATIONS);
        assertEquals(Status.PASS, migrations.status(), migrations::toString);
    }

    @Test
    void an_element_marked_dropped_needs_no_rule(@TempDir Path dir) throws IOException {
        String dropped = DEPRECATING_API.replace("@Deprecated(forRemoval = true) public static String old",
                "@Deprecated(forRemoval = true) @com.botmaker.plugin.api.meta.Migrate.Dropped(\"nothing replaces it\")"
                        + " public static String old");
        String rules = ALL_RULES.replace("@Migrate(Api.class) static String old(String who) { return Api.greet(who); }",
                "");
        CheckResult migrations = result(PluginValidator.validate(
                apart(dir, dropped, rules)), Check.MIGRATIONS);
        assertEquals(Status.PASS, migrations.status(), migrations::toString);
    }

    /** A rule writes a type variable by name and an inner class's constructor without its enclosing instance. */
    @Test
    void a_generic_method_and_an_inner_constructor_match_their_rules(@TempDir Path dir) throws IOException {
        String api = GOOD_API.replace("public final class Api {", """
                public final class Api {
                    @Deprecated(forRemoval = true) public static <T extends Number> T first(T value) { return value; }
                    public class Inner { @Deprecated(forRemoval = true) public Inner(String name) { } }
                    @Deprecated(forRemoval = true) static void hidden() { }
                """);
        String rules = """
                package p;
                import com.botmaker.plugin.api.meta.Migrate;
                public final class Migrations {
                    @Migrate(Api.class) static <T extends Number> T first(T value) { return value; }
                    @Migrate(value = Api.Inner.class, kind = Migrate.Kind.CONSTRUCTOR) static Object inner(String name) { return name; }
                }
                """;
        CheckResult migrations = result(PluginValidator.validate(apart(dir, api, rules)),
                Check.MIGRATIONS);
        assertEquals(Status.PASS, migrations.status(), migrations::toString);
        assertTrue(migrations.detail().getFirst().startsWith("2 element(s)"), migrations.detail()::toString);
    }

    @Test
    void a_rule_for_another_overload_leaves_the_element_open(@TempDir Path dir) throws IOException {
        String rules = ALL_RULES.replace("static String old(String who)", "static String old(int who)")
                .replace("return Api.greet(who);", "return \"\";");
        CheckResult migrations = result(PluginValidator.validate(
                apart(dir, DEPRECATING_API, rules)), Check.MIGRATIONS);
        assertEquals(Status.FAIL, migrations.status(), migrations::toString);
        assertEquals(1, migrations.detail().size(), migrations.detail()::toString);
        assertTrue(migrations.detail().getFirst().startsWith("p.Api#old(String)"), migrations.detail()::toString);
    }

    // ------------------------------------------------------------------------------------------------
    // removals
    // ------------------------------------------------------------------------------------------------

    /** {@link #GOOD_API} as the last release had it, with {@code extra} in its class. */
    private static String lastApi(String extra) {
        return GOOD_API.replace("public final class Api {", "public final class Api {\n" + extra);
    }

    /** This build ({@link #GOOD_API} and {@code now}) after a last release compiled from {@code before}. */
    private static PluginSubject released(Path dir, String pom, List<String> before, String... now)
            throws IOException {
        Path old = dir.resolve("old");
        // Its own pom beside its classes, as every release's jar has: it says which half was the plugin's then.
        Path classes = declare(compile(old, before.toArray(String[]::new)), "p.plugin.GoodPlugin").getFirst();
        List<String> sources = new ArrayList<>(List.of(GOOD_API));
        sources.addAll(List.of(now));
        return apartWith(dir.resolve("new"), pom, sources.toArray(String[]::new))
                .after(LastRelease.of("v0.1.0", classes, old.resolve("src")));
    }

    @Test
    void a_first_release_passes_and_an_unknown_last_release_is_a_skip(@TempDir Path dir) throws IOException {
        PluginSubject subject = apart(dir, GOOD_API);
        assertEquals(Status.SKIP, result(PluginValidator.validate(subject), Check.REMOVALS).status());
        CheckResult first = result(PluginValidator.validate(subject.after(LastRelease.none())), Check.REMOVALS);
        assertEquals(Status.PASS, first.status(), first::toString);
    }

    @Test
    void an_element_gone_that_the_last_release_did_not_deprecate_fails(@TempDir Path dir) throws IOException {
        CheckResult removals = result(PluginValidator.validate(released(dir, GOOD_POM,
                List.of(lastApi("public static String gone(String who) { return who; }")))), Check.REMOVALS);
        assertEquals(Status.FAIL, removals.status(), removals::toString);
        assertEquals(1, removals.detail().size(), removals::toString);
        assertTrue(removals.detail().getFirst().startsWith("p.Api#gone(String) is gone, and v0.1.0 did not"
                + " deprecate it for removal"), removals::toString);
    }

    @Test
    void an_element_gone_after_its_deprecation_needs_that_release_to_say_what_replaces_it(@TempDir Path dir)
            throws IOException {
        String deprecated = lastApi("private static String said(String who) { return who; }\n"
                + "@Deprecated(forRemoval = true) public static String gone(String who) { return said(who); }");
        // In the plugin's own half, as the SDK keeps its rules: a public class of p would be gone itself.
        String rule = """
                package p.plugin;
                import com.botmaker.plugin.api.meta.Migrate;
                import p.Api;
                public final class Migrations {
                    @Migrate(Api.class) static String gone(String who) { return Api.greet(who); }
                }
                """;
        CheckResult ruled = result(PluginValidator.validate(released(dir.resolve("a"), GOOD_POM,
                List.of(deprecated, rule))), Check.REMOVALS);
        assertEquals(Status.PASS, ruled.status(), ruled::toString);

        PluginSubject open = released(dir.resolve("b"), GOOD_POM, List.of(deprecated));
        CheckResult bare = result(PluginValidator.validate(open), Check.REMOVALS);
        assertEquals(Status.FAIL, bare.status(), bare::toString);
        assertTrue(bare.detail().getFirst().startsWith("p.Api#gone(String) is gone, and v0.1.0 deprecated it with"
                + " no @Migrate rule"), bare::toString);

        LastRelease unpublished = LastRelease.of("v0.1.0", open.last().classes(), null);
        CheckResult unread = result(PluginValidator.validate(open.after(unpublished)), Check.REMOVALS);
        assertEquals(Status.WARN, unread.status(), unread::toString);
        assertTrue(unread.detail().getFirst().contains("sources jar could not be had"), unread::toString);
    }

    @Test
    void a_type_listed_as_removed_passes_and_a_listing_that_removes_nothing_warns(@TempDir Path dir)
            throws IOException {
        String gone = """
                package p;
                public final class Gone { public static int one() { return 1; } }
                """;
        String listing = GOOD_POM.replace("<dependencies>",
                "<properties><botmaker.removed>p.Gone</botmaker.removed></properties><dependencies>");
        CheckResult listed = result(PluginValidator.validate(released(dir.resolve("a"), listing,
                List.of(GOOD_API, gone))), Check.REMOVALS);
        assertEquals(Status.PASS, listed.status(), listed::toString);

        CheckResult stale = result(PluginValidator.validate(released(dir.resolve("b"),
                listing.replace("p.Gone<", "p.Gone, p.never.*<"), List.of(GOOD_API, gone))), Check.REMOVALS);
        assertEquals(Status.WARN, stale.status(), stale::toString);
        assertEquals(List.of("<botmaker.removed> names p.never.*, which removes nothing since v0.1.0: take it out"),
                stale.detail());

        CheckResult unlisted = result(PluginValidator.validate(released(dir.resolve("c"), GOOD_POM,
                List.of(GOOD_API, gone))), Check.REMOVALS);
        assertEquals(Status.FAIL, unlisted.status(), unlisted::toString);
        assertEquals(1, unlisted.detail().size(), "a type gone is said once, not for each member: " + unlisted);
    }

    @Test
    void a_member_moved_to_a_supertype_or_retyped_is_not_gone(@TempDir Path dir) throws IOException {
        String before = lastApi("public String name() { return \"\"; }\npublic static int count() { return 0; }");
        String base = """
                package p;
                public abstract class Base { public String name() { return ""; } }
                """;
        String now = GOOD_API.replace("public final class Api {",
                "public final class Api extends Base {\npublic static long count() { return 0; }");
        PluginSubject subject = released(dir, GOOD_POM, List.of(before));
        Path fresh = dir.resolve("now");
        PluginSubject moved = apart(fresh, now, base).after(subject.last());
        CheckResult removals = result(PluginValidator.validate(moved), Check.REMOVALS);
        assertEquals(Status.PASS, removals.status(), removals::toString);

        // The supertype in another jar of the classpath, as a plugin's base class from plugin-basics would be.
        Path other = compile(dir.resolve("other"), base.replace("package p;", "package q;"));
        String outside = now.replace("extends Base", "extends q.Base");
        List<String> all = new ArrayList<>(List.of(PLUGIN_APART, outside));
        Path classes = compileWith(dir.resolve("outside"), List.of(other), all.toArray(String[]::new));
        List<Path> classpath = new ArrayList<>(declare(classes, "p.plugin.GoodPlugin"));
        classpath.add(other);
        Path pom = Files.writeString(dir.resolve("outside/pom.xml"), GOOD_POM);
        CheckResult across = result(PluginValidator.validate(PluginSubject.local(classpath, pom)
                .after(subject.last())), Check.REMOVALS);
        assertEquals(Status.PASS, across.status(), across::toString);
    }

    /** A listing names a type gone: it cannot hide a member gone from a type that stays. */
    @Test
    void a_listed_type_that_stays_hides_none_of_its_members(@TempDir Path dir) throws IOException {
        String listing = GOOD_POM.replace("<dependencies>",
                "<properties><botmaker.removed>p.Api</botmaker.removed></properties><dependencies>");
        CheckResult removals = result(PluginValidator.validate(released(dir, listing,
                List.of(lastApi("public static String gone(String who) { return who; }")))), Check.REMOVALS);
        assertEquals(Status.FAIL, removals.status(), removals::toString);
        assertTrue(removals.detail().getFirst().startsWith("p.Api#gone(String) is gone"), removals::toString);
    }

    /** Still there by name and parameters, and every bot that wrote it stops compiling. */
    @Test
    void a_member_made_static_or_not_or_protected_is_a_change_and_a_wider_one_is_none(@TempDir Path dir)
            throws IOException {
        String before = """
                package p;
                public abstract class Shape {
                    public Shape() { }
                    public static String one(String who) { return who; }
                    public String two() { return ""; }
                    public String three() { return ""; }
                    protected String four() { return ""; }
                }
                """;
        String now = """
                package p;
                public abstract class Shape {
                    protected Shape() { }
                    public String one(String who) { return who; }
                    public static String two() { return ""; }
                    protected String three() { return ""; }
                    public String four() { return ""; }
                }
                """;
        CheckResult changed = result(PluginValidator.validate(released(dir.resolve("a"), GOOD_POM,
                List.of(GOOD_API, before), now)), Check.REMOVALS);
        assertEquals(Status.FAIL, changed.status(), changed::toString);
        assertEquals(List.of("p.Shape#one(String) is no longer static, and v0.1.0 did not deprecate it for removal.",
                "p.Shape#three() was made protected, and v0.1.0 did not deprecate it for removal.",
                "p.Shape#two() was made static, and v0.1.0 did not deprecate it for removal."),
                changed.detail().stream().map(line -> line.substring(0, line.indexOf(" Put it back"))).sorted()
                        .toList());

        CheckResult same = result(PluginValidator.validate(released(dir.resolve("b"), GOOD_POM,
                List.of(GOOD_API, before), before)), Check.REMOVALS);
        assertEquals(Status.PASS, same.status(), same::toString);
    }

    /** The JDK is in no entry of the classpath, and a member its types still declare is there for a bot. */
    @Test
    void a_deleted_override_the_jdk_still_provides_is_not_gone(@TempDir Path dir) throws IOException {
        String stamp = """
                package p;
                public abstract class Stamp extends java.util.Date {
                    @Override public int compareTo(java.util.Date other) { return 0; }
                    @Override public String toString() { return ""; }
                }
                """;
        String names = """
                package p;
                public abstract class Names implements java.util.Comparator<String> {
                    @Override public int hashCode() { return 1; }
                    @Override public java.util.Comparator<String> reversed() { return this; }
                }
                """;
        String bareStamp = "package p;\npublic abstract class Stamp extends java.util.Date { }\n";
        String bareNames = "package p;\npublic abstract class Names implements java.util.Comparator<String> { }\n";
        CheckResult inherited = result(PluginValidator.validate(released(dir.resolve("a"), GOOD_POM,
                List.of(lastApi("@Override public String toString() { return \"\"; }"), stamp, names),
                bareStamp, bareNames)), Check.REMOVALS);
        assertEquals(Status.PASS, inherited.status(), inherited::toString);

        // Neither is left: an interface's static method is nobody's to inherit, and Object's clone() is protected.
        String own = """
                package p;
                public abstract class Names implements java.util.Comparator<String> {
                    public static java.util.Comparator<String> naturalOrder() { return null; }
                    @Override public Object clone() { return this; }
                }
                """;
        CheckResult gone = result(PluginValidator.validate(released(dir.resolve("b"), GOOD_POM,
                List.of(GOOD_API, own), bareNames)), Check.REMOVALS);
        assertEquals(Status.FAIL, gone.status(), gone::toString);
        assertEquals(2, gone.detail().size(), gone::toString);
        assertTrue(gone.detail().stream().anyMatch(line -> line.startsWith("p.Names#naturalOrder() is gone")),
                gone::toString);
        assertTrue(gone.detail().stream().anyMatch(line -> line.startsWith("p.Names#clone() is gone")),
                gone::toString);
    }

    /** Each release has its own plugin package: this one's says nothing of what the last one offered. */
    @Test
    void a_plugin_class_moved_into_the_apis_package_hides_no_removal(@TempDir Path dir) throws IOException {
        PluginSubject before = released(dir.resolve("a"), GOOD_POM,
                List.of(lastApi("public static String gone(String who) { return who; }")));
        PluginSubject moved = subject(dir.resolve("b"), GOOD_POM).after(before.last());
        CheckResult removals = result(PluginValidator.validate(moved), Check.REMOVALS);
        assertEquals(Status.FAIL, removals.status(), removals::toString);
        assertEquals(1, removals.detail().size(), removals::toString);
        assertTrue(removals.detail().getFirst().startsWith("p.Api is gone"), removals::toString);
    }

    // ------------------------------------------------------------------------------------------------
    // the library's moves
    // ------------------------------------------------------------------------------------------------

    /** The library {@code g:greeter} as the last release pinned it. */
    private static final String LIBRARY_THEN = """
            package g;
            public final class Greeting {
                public static String hello(String who) { return who; }
                public static String gone(String who) { return who; }
                public static String shaped(String who) { return who; }
            }
            """;

    /** {@link #LIBRARY_THEN} with {@code gone} removed and {@code shaped} given a second parameter. */
    private static final String LIBRARY_MOVED = """
            package g;
            public final class Greeting {
                public static String hello(String who) { return who; }
                public static String shaped(String who, int times) { return who.repeat(times); }
            }
            """;

    /**
     * A plugin built against the library compiled from {@code now}, its last release pinning the one compiled from
     * {@code then}; {@code sources} beside {@link #PLUGIN_APART} and {@link #GOOD_API}.
     */
    private static PluginSubject pinning(Path dir, String pom, List<String> then, String now, String... sources)
            throws IOException {
        Path before = compile(dir.resolve("library-then"), then.toArray(String[]::new));
        Path after = compile(dir.resolve("library-now"), now);
        List<String> all = new ArrayList<>(List.of(PLUGIN_APART, GOOD_API));
        all.addAll(List.of(sources));
        Path classes = compileWith(dir.resolve("plugin"), List.of(after), all.toArray(String[]::new));
        List<Path> classpath = new ArrayList<>(declare(classes, "p.plugin.GoodPlugin"));
        classpath.add(after);
        Path pomFile = Files.writeString(dir.resolve("plugin/pom.xml"), pom);
        return PluginSubject.local(classpath, pomFile).after(LastRelease.of("v0.1.0", classes, null)
                .pinning(LastRelease.Library.of("g:greeter", before, after)));
    }

    @Test
    void an_unchanged_library_passes(@TempDir Path dir) throws IOException {
        CheckResult library = result(PluginValidator.validate(pinning(dir, GOOD_POM, List.of(LIBRARY_THEN),
                LIBRARY_THEN)), Check.LIBRARY_REMOVALS);
        assertEquals(Status.PASS, library.status(), library::toString);
    }

    @Test
    void a_library_member_removed_or_reshaped_needs_a_rule_in_the_plugin(@TempDir Path dir) throws IOException {
        CheckResult bare = result(PluginValidator.validate(pinning(dir.resolve("a"), GOOD_POM,
                List.of(LIBRARY_THEN), LIBRARY_MOVED)), Check.LIBRARY_REMOVALS);
        assertEquals(Status.FAIL, bare.status(), bare::toString);
        assertEquals(2, bare.detail().size(), bare::toString);
        assertTrue(bare.detail().stream().anyMatch(line -> line.startsWith("g.Greeting#gone(String) is gone from"
                + " g:greeter since v0.1.0, and the plugin has no @Migrate rule for it")), bare::toString);
        assertTrue(bare.detail().stream().anyMatch(line -> line.startsWith("g.Greeting#shaped(String) is gone")),
                bare::toString);

        String rules = """
                package p.plugin;
                import com.botmaker.plugin.api.meta.Migrate;
                import g.Greeting;
                public final class Migrations {
                    @Migrate(Greeting.class) static String gone(String who) { return Greeting.hello(who); }
                    @Migrate(Greeting.class) static String shaped(String who) { return Greeting.shaped(who, 1); }
                }
                """;
        CheckResult ruled = result(PluginValidator.validate(pinning(dir.resolve("b"), GOOD_POM,
                List.of(LIBRARY_THEN), LIBRARY_MOVED, rules)), Check.LIBRARY_REMOVALS);
        assertEquals(Status.PASS, ruled.status(), ruled::toString);
    }

    /** What the check says to write is what it takes: each line's rule, given a body, passes it. */
    @Test
    void the_rules_it_advises_satisfy_it(@TempDir Path dir) throws IOException {
        String then = LIBRARY_THEN.replace("public final class Greeting {", """
                public final class Greeting {
                    public static final String NAME = "n";
                    public String tone = "";
                    public Greeting(int times) { }
                    public Greeting() { }
                    public String said(String who) { return who; }
                """);
        String now = LIBRARY_THEN.replace("public final class Greeting {", """
                public final class Greeting {
                    public Greeting() { }
                    public static String said(String who) { return who; }
                """);
        CheckResult bare = result(PluginValidator.validate(pinning(dir.resolve("a"), GOOD_POM, List.of(then), now)),
                Check.LIBRARY_REMOVALS);
        assertEquals(Status.FAIL, bare.status(), bare::toString);
        assertEquals(4, bare.detail().size(), bare::toString);
        assertTrue(bare.detail().stream().anyMatch(line -> line.startsWith("g.Greeting#said(String) was made static"
                + " in g:greeter since v0.1.0")), bare::toString);

        StringBuilder rules = new StringBuilder("package p.plugin;\nimport com.botmaker.plugin.api.meta.Migrate;\n"
                + "import g.Greeting;\npublic final class Migrations {\n");
        for (String line : bare.detail()) {
            int from = line.indexOf(": write ") + ": write ".length();
            rules.append(line, from, line.indexOf(" in the plugin, its body")).append(" { return null; }\n");
        }
        String written = rules.append("}\n").toString().replace("…", "String");
        assertTrue(written.contains("String tone(@Migrate.Self Greeting self)"), written);
        CheckResult ruled = result(PluginValidator.validate(pinning(dir.resolve("b"), GOOD_POM, List.of(then), now,
                written)), Check.LIBRARY_REMOVALS);
        assertEquals(Status.PASS, ruled.status(), ruled.detail()::toString);
    }

    @Test
    void a_library_type_listed_as_removed_passes_and_its_listing_is_not_stale(@TempDir Path dir) throws IOException {
        String farewell = """
                package g;
                public final class Farewell { public static String bye() { return "bye"; } }
                """;
        String listing = GOOD_POM.replace("<dependencies>",
                "<properties><botmaker.removed>g.Farewell</botmaker.removed></properties><dependencies>");
        List<CheckResult> results = PluginValidator.validate(pinning(dir.resolve("a"), listing,
                List.of(LIBRARY_THEN, farewell), LIBRARY_THEN));
        CheckResult library = result(results, Check.LIBRARY_REMOVALS);
        assertEquals(Status.PASS, library.status(), library::toString);
        CheckResult removals = result(results, Check.REMOVALS);
        assertEquals(Status.PASS, removals.status(), removals::toString);

        CheckResult unlisted = result(PluginValidator.validate(pinning(dir.resolve("b"), GOOD_POM,
                List.of(LIBRARY_THEN, farewell), LIBRARY_THEN)), Check.LIBRARY_REMOVALS);
        assertEquals(Status.FAIL, unlisted.status(), unlisted::toString);
        assertEquals(1, unlisted.detail().size(), "a type gone is said once: " + unlisted);
        assertTrue(unlisted.detail().getFirst().contains("@Migrate(name = \"g.Farewell\", kind = Migrate.Kind.TYPE)"),
                unlisted::toString);

        String rule = """
                package p.plugin;
                import com.botmaker.plugin.api.meta.Migrate;
                public final class Migrations {
                    @Migrate(name = "g.Farewell", kind = Migrate.Kind.TYPE) static String farewell() { return "bye"; }
                }
                """;
        CheckResult ruled = result(PluginValidator.validate(pinning(dir.resolve("c"), GOOD_POM,
                List.of(LIBRARY_THEN, farewell), LIBRARY_THEN, rule)), Check.LIBRARY_REMOVALS);
        assertEquals(Status.PASS, ruled.status(), ruled::toString);
    }

    @Test
    void a_library_member_retyped_alone_is_not_gone(@TempDir Path dir) throws IOException {
        String retyped = LIBRARY_THEN.replace("public static String hello(String who) { return who; }",
                "public static CharSequence hello(String who) { return who; }");
        CheckResult library = result(PluginValidator.validate(pinning(dir, GOOD_POM, List.of(LIBRARY_THEN),
                retyped)), Check.LIBRARY_REMOVALS);
        assertEquals(Status.PASS, library.status(), library::toString);
    }

    // ------------------------------------------------------------------------------------------------
    // palette
    // ------------------------------------------------------------------------------------------------

    /**
     * Palette steps that contradict each other are a {@code problems()} entry rather than an exception — the
     * contract collects malformed-catalog complaints instead of throwing, because no malformed catalog may be
     * the reason a project will not open. This check is what turns that into a refusal at the one moment
     * refusing is useful.
     */
    @Test
    void contradicting_palette_steps_fail(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM, GOOD_PLUGIN.replace(
                ".hidden((Ref.Of1<String, String>) Api::helper);",
                ".hidden((Ref.Of1<String, String>) Api::helper).label((Ref.Of1<String, String>) Api::helper, \"Help\");"),
                GOOD_API);
        CheckResult palette = result(PluginValidator.validate(subject), Check.PALETTE);
        assertEquals(Status.FAIL, palette.status());
        assertTrue(palette.detail().getFirst().contains("p.GoodPlugin$Palette"), palette.detail()::toString);
    }

    @Test
    void the_good_plugins_palette_is_its_steps(@TempDir Path dir) throws IOException {
        CheckResult palette = result(PluginValidator.validate(subject(dir, GOOD_POM)), Check.PALETTE);
        assertEquals(Status.PASS, palette.status(), palette.detail()::toString);
        assertTrue(palette.detail().toString().contains("1 facade(s), 1 member(s)"), palette.detail()::toString);
    }

    // ------------------------------------------------------------------------------------------------
    // types
    // ------------------------------------------------------------------------------------------------

    @Test
    void the_good_plugins_type_round_trips(@TempDir Path dir) throws IOException {
        CheckResult types = result(PluginValidator.validate(subject(dir, GOOD_POM)), Check.TYPES);
        assertEquals(Status.PASS, types.status(), types::toString);
        assertTrue(types.detail().getFirst().contains("1 round-tripped"), types.detail()::toString);
    }

    /** The host's own rule, asked before anyone installs the pair: one class, one owner. */
    @Test
    void two_plugins_may_not_own_one_type(@TempDir Path dir) throws IOException {
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API, OTHER_PLUGIN);
        List<Path> classpath = declare(classes, "p.GoodPlugin", "p.OtherPlugin");
        CheckResult types = result(PluginValidator.validate(PluginSubject.local(classpath, null)),
                Check.TYPES);
        assertEquals(Status.FAIL, types.status());
        assertTrue(types.detail().getFirst().contains("already declares"), types.detail()::toString);
    }

    /** A value that changes on the way through {@code build} is a value rewritten on every save. */
    @Test
    void a_component_type_must_round_trip(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM,
                GOOD_PLUGIN.replace("new Greeting((String) parts.get(0),", "new Greeting(\"someone else\","),
                GOOD_API);
        CheckResult types = result(PluginValidator.validate(subject), Check.TYPES);
        assertEquals(Status.FAIL, types.status());
        assertTrue(types.detail().getFirst().contains("does not survive"), types.detail()::toString);
    }

    /**
     * A type written by two factories, each {@code when} its own values: {@code Tag.named("x")} for the fresh one,
     * {@code Tag.numbered(n)} for a numbered one, which refuses 0. The fresh value is the first's to write.
     */
    private static final String TAG_PLUGIN = """
            package p;
            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.TypeHolder;
            import com.botmaker.plugin.api.slot.ValueContext;
            import com.botmaker.plugin.api.value.ComponentType;
            import com.botmaker.plugin.api.value.DeclaredCall;
            import com.botmaker.plugin.api.value.DeclaredCallType;
            import com.botmaker.plugin.api.value.PluginType;
            import java.util.List;
            public final class TagPlugin extends DeclaredPlugin {
                public TagPlugin() { super(StudioPlugin.declare().types(Parts.class)); }
                public static final class Parts implements TypeHolder {
                    @Override public List<PluginType<?>> types() { return List.of(TAG); }
                    @Override public List<ComponentType<?>> components() { return List.of(NUMBERED); }
                }
                public record Tag(String name, int number) {
                    public static Tag named(String name) { return new Tag(name, 0); }
                    public static Tag numbered(int number) {
                        if (number <= 0) throw new IllegalArgumentException("a number from 1");
                        return new Tag("", number);
                    }
                }
                static javafx.scene.Node editor(ValueContext ctx) { return null; }
                public static final DeclaredCallType<Tag> TAG = PluginType.value(Tag.class)
                        .fresh(() -> Tag.named("x"))
                        .editor(() -> TagPlugin::editor)
                        .writtenAs(Tag::named, Tag::name)
                        .when(tag -> tag.number() == 0);
                public static final DeclaredCall<Tag> NUMBERED = ComponentType.part(Tag.class)
                        .writtenAs(Tag::numbered, Tag::number)
                        .when(tag -> tag.number() != 0);
            }
            """;

    @Test
    void a_fresh_value_round_trips_through_the_declaration_that_writes_it(@TempDir Path dir) throws IOException {
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API, TAG_PLUGIN);
        List<Path> classpath = declare(classes, "p.GoodPlugin", "p.TagPlugin");
        CheckResult types = result(PluginValidator.validate(PluginSubject.local(classpath, null)),
                Check.TYPES);
        assertEquals(Status.PASS, types.status(), types::toString);
    }

    @Test
    void a_fresh_value_no_declaration_writes_fails(@TempDir Path dir) throws IOException {
        String declinesIt = TAG_PLUGIN.replace(".when(tag -> tag.number() == 0)", ".when(tag -> tag.number() == 7)");
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API, declinesIt);
        List<Path> classpath = declare(classes, "p.GoodPlugin", "p.TagPlugin");
        CheckResult types = result(PluginValidator.validate(PluginSubject.local(classpath, null)),
                Check.TYPES);
        assertEquals(Status.FAIL, types.status());
        assertTrue(types.detail().getFirst().contains("none of its declarations writes"), types.detail()::toString);
    }

    @Test
    void a_when_that_throws_is_reported_not_thrown(@TempDir Path dir) throws IOException {
        String throwsIt = TAG_PLUGIN.replace(".when(tag -> tag.number() != 0)",
                ".when(tag -> { throw new IllegalStateException(\"boom\"); })");
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API, throwsIt);
        List<Path> classpath = declare(classes, "p.GoodPlugin", "p.TagPlugin");
        CheckResult types = result(PluginValidator.validate(PluginSubject.local(classpath, null)),
                Check.TYPES);
        assertEquals(Status.FAIL, types.status());
        assertTrue(types.detail().getFirst().contains("writes(fresh()) threw"), types.detail()::toString);
    }

    @Test
    void a_type_with_no_fresh_value_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM,
                GOOD_PLUGIN.replace("return new Greeting(\"world\", 1);", "return null;"), GOOD_API);
        CheckResult types = result(PluginValidator.validate(subject), Check.TYPES);
        assertEquals(Status.FAIL, types.status());
        assertTrue(types.detail().getFirst().contains("neither fresh() nor freshCall()"),
                types.detail()::toString);
    }

    /**
     * A plugin declaring {@code Bag}, written {@code new Bag(<PART> items)} — {@code PART} stands for the part's
     * declared type. Its fresh value is empty, so it round-trips whatever the part is: only the walk over the
     * declared parts can tell a bag the host could write once filled from one it never could.
     */
    private static final String BAG_PLUGIN = """
            package p;
            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.TypeHolder;
            import com.botmaker.plugin.api.ValueHolder;
            import com.botmaker.plugin.api.slot.ValueContext;
            import com.botmaker.plugin.api.source.ManagedValue;
            import com.botmaker.plugin.api.value.ComponentType;
            import com.botmaker.plugin.api.value.EditableType;
            import com.botmaker.plugin.api.value.PluginType;
            import java.util.List;
            public final class BagPlugin extends DeclaredPlugin {
                public BagPlugin() {
                    super(StudioPlugin.declare().types(Types.class).values(Values.class));
                }
                public static final class Types implements TypeHolder {
                    @Override public List<PluginType<?>> types() { return declaredTypes(); }
                }
                public static final class Values implements ValueHolder {
                    @Override public List<ManagedValue<?>> values() { return declaredValues(); }
                }
                public static List<ManagedValue<?>> declaredValues() { return List.of(); }
                public static List<PluginType<?>> declaredTypes() { return List.of(new BagType()); }

                public static final class Loose { }
                public enum Kind { SMALL, LARGE }

                public static final class Bag {
                    final PART items;
                    public Bag(PART items) { this.items = items; }
                }

                public static final class BagType implements EditableType<Bag>, ComponentType<Bag> {
                    @Override public Class<Bag> type() { return Bag.class; }
                    @Override public Bag fresh() { return new Bag(null); }
                    @Override public javafx.scene.Node editor(ValueContext ctx) { return null; }
                    @Override public List<Class<?>> componentTypes() { return List.of(PART_RAW.class); }
                    @Override public List<Object> components(Bag b) { return java.util.Arrays.asList(b.items); }
                    @Override public Bag build(List<Object> parts) { return new Bag((PART) parts.get(0)); }
                }
            }
            """;

    private static CheckResult bagTypes(Path dir, String part, String raw) throws IOException {
        Path classes = compile(dir, BAG_PLUGIN.replace("PART_RAW", raw).replace("PART", part));
        return result(PluginValidator.validate(PluginSubject.local(declare(classes, "p.BagPlugin"), null)),
                Check.TYPES);
    }

    /** A part nobody declares: the empty bag round-trips, and the first one holding a part could not be written. */
    @Test
    void a_part_no_plugin_declares_fails(@TempDir Path dir) throws IOException {
        CheckResult types = bagTypes(dir, "Loose", "Loose");
        assertEquals(Status.FAIL, types.status(), types::toString);
        assertTrue(types.detail().getFirst().contains("holds p.BagPlugin$Loose, which no loaded plugin declares"),
                types.detail()::toString);
    }

    /** The same part inside a list: the host writes the {@code List.of(…)} and still has nothing for the element. */
    @Test
    void a_list_of_parts_no_plugin_declares_fails(@TempDir Path dir) throws IOException {
        CheckResult types = bagTypes(dir, "List<Loose>", "List");
        assertEquals(Status.FAIL, types.status(), types::toString);
        assertTrue(types.detail().getFirst().contains("part 0 (java.util.List<p.BagPlugin$Loose>)"),
                types.detail()::toString);
    }

    /** A functional interface is written whole as {@code Owner::method}: its type argument is never a value. */
    @Test
    void a_functional_part_over_an_undeclared_type_passes(@TempDir Path dir) throws IOException {
        CheckResult types = bagTypes(dir, "java.util.function.Consumer<Loose>", "java.util.function.Consumer");
        assertEquals(Status.PASS, types.status(), types::toString);
    }

    /** A {@code Class} part with no grouped open set to write it from: nothing a host could write a literal of. */
    @Test
    void a_class_part_with_no_grouped_set_fails(@TempDir Path dir) throws IOException {
        CheckResult types = bagTypes(dir, "Class<? extends Loose>", "Class");
        assertEquals(Status.FAIL, types.status(), types::toString);
        assertTrue(types.detail().getFirst().contains("class literal of p.BagPlugin$Loose"), types.detail()::toString);
    }

    /**
     * The same part beside a grouped open set of {@code Tag}s ({@code ofEnumGroups(…).groupedAs(…)}): the host writes a
     * class literal of one of the bot's nested enums ({@code Activities.Collect.class}), so it passes (2026-10-11).
     */
    @Test
    void a_class_part_a_grouped_set_writes_passes(@TempDir Path dir) throws IOException {
        String plugin = BAG_PLUGIN.replace("PART_RAW", "Class").replace("PART", "Class<? extends Tag>").replace(
                NO_VALUES,
                MARKER + "public interface Tag { } "
                        + "public static Tag tag(String group, String name) { return new Tag() { }; } "
                        + "public static Loose group(String name) { return new Loose(); } "
                        + "public static List<ManagedValue<?>> declaredValues() {"
                        + " return List.of(ManagedValue.openSet(GreetingValue.Id.GREETINGS)"
                        + ".ofEnumGroups(Tag.class, BagPlugin::tag).groupedAs(Loose.class, BagPlugin::group)"
                        + ".in(GreetingValue.Holder.TAGS).because(\"why\")); }");
        Path classes = compile(dir, plugin);
        CheckResult types = result(PluginValidator.validate(PluginSubject.local(declare(classes, "p.BagPlugin"),
                null)), Check.TYPES);
        assertEquals(Status.PASS, types.status(), types::toString);
    }

    /** Containers over what the host writes itself — literals and enums, nested — are writable all the way down. */
    @Test
    void containers_of_literals_and_enums_pass(@TempDir Path dir) throws IOException {
        CheckResult types = bagTypes(dir, "java.util.Map<String, List<Kind>>", "java.util.Map");
        assertEquals(Status.PASS, types.status(), types::toString);
    }

    // ------------------------------------------------------------------------------------------------
    // managed values
    // ------------------------------------------------------------------------------------------------

    /** The plugin's own managed marker, nested in the plugin class: each test's id is one of its constants. */
    private static final String MARKER = "@com.botmaker.plugin.api.managed.ManagedMarker"
            + " @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)"
            + " public @interface GreetingValue { Id value();"
            + " enum Id implements com.botmaker.plugin.api.managed.ManagedId<Holder> { GREETING, CLOCK, GREETINGS, CLOCKS }"
            + " enum Holder { VALUES, GREETINGS, CLOCKS, SHEETS, TAGS } } ";

    /**
     * The good plugin, declaring {@code values} (Java expressions of {@code ManagedValue}) as its managed values,
     * with {@link #MARKER} beside them.
     */
    private static String managing(String... values) {
        return GOOD_PLUGIN.replace(NO_VALUES, MARKER + "public static List<ManagedValue<?>> declaredValues() {"
                + " return List.of(" + String.join(", ", values) + "); }");
    }

    /** What a fixture plugin declares as its managed values when a test gives it none. */
    private static final String NO_VALUES = "public static List<ManagedValue<?>> declaredValues() { return List.of(); }";

    /** Where a fixture plugin's helpers go: before its types. */
    private static final String TYPES = "public static List<PluginType<?>> declaredTypes() {";

    /** {@code ManagedValue.method(GreetingValue.Id.<constant>)}, to be continued with its steps. */
    private static String method(String constant) {
        return "com.botmaker.plugin.api.source.ManagedValue.method(GreetingValue.Id." + constant + ")";
    }

    /** {@code ManagedValue.openSet(GreetingValue.Id.<constant>)}, to be continued with its steps. */
    private static String openSet(String constant) {
        return "com.botmaker.plugin.api.source.ManagedValue.openSet(GreetingValue.Id." + constant + ")";
    }

    private static CheckResult managed(Path dir, String... values) throws IOException {
        return result(PluginValidator.validate(subject(dir, GOOD_POM, managing(values), GOOD_API)), Check.MANAGED);
    }

    @Test
    void a_plugin_with_no_managed_values_passes(@TempDir Path dir) throws IOException {
        CheckResult managed = result(PluginValidator.validate(subject(dir, GOOD_POM)), Check.MANAGED);
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    /** A declared type, starting as its fresh value: the method a host writes returns exactly that. */
    @Test
    void a_value_of_a_declared_type_passes(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir, method("GREETING")
                + ".in(GreetingValue.Holder.VALUES).holds(Greeting.class, null)"
                + ".because(\"Edit it in the Greeting window.\")");
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    @Test
    void a_type_no_plugin_declares_cannot_be_written(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir, method("CLOCK")
                + ".in(GreetingValue.Holder.VALUES).holds(java.time.Clock.class, java.time.Clock.systemUTC())"
                + ".because(\"why\")");
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("no loaded plugin declares"), managed.detail()::toString);
    }

    /** The host's grammar writes a list itself, as it does a generic parameter's: the method a bot's data sits in. */
    @Test
    void a_method_holding_a_list_passes(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir, method("CLOCK")
                + ".in(GreetingValue.Holder.VALUES).holds(java.util.List.class, java.util.List.of())"
                + ".because(\"why\")");
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    /** An open set's constants are written as values of its element type: a declared one passes. */
    @Test
    void an_open_set_of_a_declared_type_passes(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir, openSet("GREETINGS")
                + ".of(Greeting.class).in(GreetingValue.Holder.GREETINGS).because(\"why\")");
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    @Test
    void an_open_set_of_a_type_no_plugin_declares_fails(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir, openSet("CLOCKS")
                + ".of(java.time.Clock.class).in(GreetingValue.Holder.CLOCKS).because(\"why\")");
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("holds constants of java.time.Clock"),
                managed.detail()::toString);
    }

    /** A sheet of nested classes ({@code ofClasses}), each returning a {@code setup} of {@code returns}. */
    private static CheckResult classes(Path dir, String returns) throws IOException {
        String plugin = managing(openSet("GREETINGS") + ".ofClasses(Sheet.class).fields(Object.class, GoodPlugin::cell)"
                + ".setup(Sheet::setup).in(GreetingValue.Holder.SHEETS).because(\"why\")").replace(
                TYPES,
                "public abstract static class Sheet { public abstract " + returns + " setup(); } "
                        + "public static Object cell(String sheet, String name) { return name; } " + TYPES);
        return result(PluginValidator.validate(subject(dir, GOOD_POM, plugin, GOOD_API)), Check.MANAGED);
    }

    /** A set of classes is code; what a host writes as a value is each class's setup (2026-10-16). */
    @Test
    void a_set_of_classes_whose_setup_is_declared_passes(@TempDir Path dir) throws IOException {
        CheckResult managed = classes(dir, "Greeting");
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    @Test
    void a_set_of_classes_whose_setup_no_plugin_declares_fails(@TempDir Path dir) throws IOException {
        CheckResult managed = classes(dir, "java.time.Clock");
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("return java.time.Clock from setup()"),
                managed.detail()::toString);
    }

    /** Opened and never created is still one method's value, not an open set (it was until 2026-10-05). */
    @Test
    void a_value_the_host_never_creates_passes(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir, method("GREETING")
                + ".openedOnly().holds(Greeting.class).because(\"why\")");
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    /** A holder is an UPPER_SNAKE constant of the marker's {@code Holder} enum (2026-11-04). */
    @Test
    void a_holder_is_an_upper_snake_constant(@TempDir Path dir) throws IOException {
        String plugin = managing(method("GREETING")
                + ".in(GreetingValue.Holder.Values).holds(Greeting.class, null).because(\"why\")")
                .replace("enum Holder { VALUES,", "enum Holder { Values, VALUES,");
        CheckResult managed = result(PluginValidator.validate(subject(dir, GOOD_POM, plugin, GOOD_API)), Check.MANAGED);
        assertEquals(Status.FAIL, managed.status());
        // The contract refuses it while the plugin declares it, so the check reports the throw.
        assertTrue(managed.detail().getFirst().contains("is not UPPER_SNAKE"), managed.detail()::toString);
    }

    /** The host writes a missing holder from its first value, so an open set shares its holder with nothing. */
    @Test
    void an_open_set_beside_a_method_in_one_holder_fails(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir,
                method("GREETING") + ".in(GreetingValue.Holder.VALUES).holds(Greeting.class, null).because(\"why\")",
                openSet("GREETINGS") + ".of(Greeting.class).in(GreetingValue.Holder.VALUES).because(\"why\")");
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("an open set is a holder of its own"),
                managed.detail()::toString);
    }

    @Test
    void methods_sharing_a_holder_pass(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir,
                method("GREETING") + ".in(GreetingValue.Holder.VALUES).holds(Greeting.class, null).because(\"why\")",
                method("CLOCK") + ".in(GreetingValue.Holder.VALUES).holds(java.util.List.class, java.util.List.of())"
                        + ".because(\"why\")");
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    /** {@code ManagedValue.param(GreetingValue.Id.<constant>)}, a String parameter starting as {@code first()}. */
    private static String param(String constant) {
        return "com.botmaker.plugin.api.source.ManagedValue.param(GreetingValue.Id." + constant + ")"
                + ".in(GreetingValue.Holder.VALUES).startsAs(GoodPlugin::first).shown(\"\").because(\"why\")";
    }

    /** The good plugin declaring {@code values}, and a pool for the parameter or type {@code pooled}. */
    private static String pooling(String pooled, String... values) {
        return managing(values)
                .replace(".values(Values.class)", ".values(Values.class).pools(Pools.class)")
                .replace(TYPES, "public static String first() { return \"a\"; }"
                        + " public static final class Pools implements com.botmaker.plugin.api.PoolHolder {"
                        + " @Override public List<com.botmaker.plugin.api.run.PluginPool<?>> pools() {"
                        + " return List.of(com.botmaker.plugin.api.run.PluginPool.fills(" + pooled + ")"
                        + ".from(services -> List.of())); } } " + TYPES);
    }

    @Test
    void a_pool_for_a_declared_parameter_passes(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM, pooling(param("CLOCK"), param("CLOCK")), GOOD_API);
        List<CheckResult> results = PluginValidator.validate(subject);
        assertEquals(Status.PASS, result(results, Check.MANAGED).status(), result(results, Check.MANAGED)::toString);
        assertEquals(Status.PASS, result(results, Check.HOLDERS).status(), result(results, Check.HOLDERS)::toString);
    }

    /** The host deals a value only for a parameter it bound in the bot, which it does for declared ones. */
    @Test
    void a_pool_for_a_parameter_the_plugin_does_not_declare_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM, pooling(param("CLOCK")), GOOD_API);
        CheckResult managed = result(PluginValidator.validate(subject), Check.MANAGED);
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("do not declare"), managed.detail()::toString);
    }

    /** The type is one of the plugin's, so a host writes its candidates. */
    @Test
    void a_pool_for_a_declared_type_passes(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM, pooling("Greeting.class"), GOOD_API);
        CheckResult managed = result(PluginValidator.validate(subject), Check.MANAGED);
        assertEquals(Status.PASS, managed.status(), managed::toString);
    }

    @Test
    void a_pool_for_a_type_the_plugin_does_not_declare_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM, pooling("String.class"), GOOD_API);
        CheckResult managed = result(PluginValidator.validate(subject), Check.MANAGED);
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("types() do not declare"), managed.detail()::toString);
    }

    @Test
    void one_id_is_one_value(@TempDir Path dir) throws IOException {
        String value = method("GREETING") + ".in(GreetingValue.Holder.VALUES)"
                + ".holds(Greeting.class, null).because(\"why\")";
        CheckResult managed = managed(dir, value, value);
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("declared twice"), managed.detail()::toString);
    }

    /** {@link #TAG_PLUGIN}, declaring a managed method of a {@code Tag} that first returns {@code initial}. */
    private static CheckResult tagged(Path dir, String plugin, String initial) throws IOException {
        String managing = plugin.replace(".types(Parts.class)", ".types(Parts.class).values(Values.class)")
                .replace("static javafx.scene.Node editor(", MARKER
                        + " public static final class Values implements com.botmaker.plugin.api.ValueHolder {"
                        + " @Override public List<com.botmaker.plugin.api.source.ManagedValue<?>> values() {"
                        + " return List.of(" + method("GREETING") + ".in(GreetingValue.Holder.VALUES)"
                        + ".holds(Tag.class, " + initial + ").because(\"why\")); } }"
                        + " static javafx.scene.Node editor(");
        Path classes = compile(dir, managing);
        List<Path> classpath = declare(classes, "p.TagPlugin");
        return result(PluginValidator.validate(PluginSubject.local(classpath, null)), Check.MANAGED);
    }

    /** A class declared as a call type and as a part: a host writes each value with the one that writes it. */
    @Test
    void a_first_value_is_taken_apart_by_the_declaration_that_writes_it(@TempDir Path dir) throws IOException {
        for (String initial : List.of("Tag.named(\"hello\")", "Tag.numbered(3)", "null")) {
            CheckResult managed = tagged(dir, TAG_PLUGIN, initial);
            assertEquals(Status.PASS, managed.status(), () -> initial + ": " + managed.detail());
        }
    }

    /** The call of a type listed in {@code types()} alone is what a host writes its values with. */
    @Test
    void a_first_value_no_declaration_writes_fails(@TempDir Path dir) throws IOException {
        CheckResult managed = tagged(dir, TAG_PLUGIN.replace("List.of(NUMBERED)", "List.of()"), "Tag.numbered(3)");
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("none of its declarations writes"), managed.detail()::toString);
    }

    /** A chain on part 0 keeps what a factory loses; a value no factory takes has nothing for it to go on. */
    @Test
    void a_chain_writes_only_what_a_factory_takes(@TempDir Path dir) throws IOException {
        String chained = TAG_PLUGIN.replace("public static Tag named(",
                        "public Tag renumbered(int number) { return new Tag(name, number); } public static Tag named(")
                .replace(".writtenAs(Tag::numbered, Tag::number)", ".<Tag, Integer, Tag>writtenAs(Tag::renumbered,"
                        + " tag -> Tag.named(tag.name()), Tag::number)");
        CheckResult alone = tagged(dir, chained, "new Tag(\"a\", 3)");
        assertEquals(Status.FAIL, alone.status());
        assertTrue(alone.detail().getFirst().contains("none of its declarations writes"), alone.detail()::toString);

        CheckResult kept = tagged(dir, chained.replace(".when(tag -> tag.number() == 0)", ""), "new Tag(\"a\", 3)");
        assertEquals(Status.PASS, kept.status(), kept.detail()::toString);
    }

    /** A host starts it as the call, so it needs no initial. */
    @Test
    void a_value_that_starts_as_a_call_needs_no_initial(@TempDir Path dir) throws IOException {
        for (String call : List.of("last", "mine")) {
            String plugin = startingAsCall("return GreetingType.class.getMethod(\"" + call + "\");")
                    .replace(NO_VALUES, MARKER + "public static List<ManagedValue<?>> declaredValues() { return List.of("
                            + method("GREETING") + ".in(GreetingValue.Holder.VALUES).holds(Greeting.class, null)"
                            + ".because(\"why\")); }");
            CheckResult managed = result(PluginValidator.validate(subject(dir, GOOD_POM, plugin, GOOD_API)),
                    Check.MANAGED);
            assertEquals(call.equals("last") ? Status.PASS : Status.FAIL, managed.status(), managed.detail()::toString);
        }
    }

    /** {@code plugin}, its palette filling the class {@code Found} by {@code Found.last()}. */
    private static String filling(String plugin) {
        return plugin.replace("return PaletteSteps.of()",
                        "return PaletteSteps.of().fills((Ref.Of0<Found>) Found::last, \"last found\")")
                .replace(TYPES, "public static final class Found { public static Found last() { return new Found(); } } "
                        + TYPES);
    }

    /** A class only a {@code fills} step declares starts as that step's call, the one Java a host has for it. */
    @Test
    void a_filled_type_starts_as_its_call_and_as_nothing_else(@TempDir Path dir) throws IOException {
        String value = method("GREETING") + ".in(GreetingValue.Holder.VALUES).holds(Found.class, %s).because(\"why\")";
        CheckResult started = result(PluginValidator.validate(
                subject(dir, GOOD_POM, filling(managing(value.formatted("null"))), GOOD_API)), Check.MANAGED);
        assertEquals(Status.PASS, started.status(), started.detail()::toString);

        CheckResult given = result(PluginValidator.validate(
                subject(dir, GOOD_POM, filling(managing(value.formatted("Found.last()"))), GOOD_API)), Check.MANAGED);
        assertEquals(Status.FAIL, given.status());
        assertTrue(given.detail().getFirst().contains("fills step"), given.detail()::toString);

        // A pool's candidates are values too, and a fill has no call that writes one.
        CheckResult pooled = result(PluginValidator.validate(
                subject(dir, GOOD_POM, filling(pooling("Found.class")), GOOD_API)), Check.MANAGED);
        assertEquals(Status.FAIL, pooled.status());
        assertTrue(pooled.detail().getFirst().contains("types() do not declare"), pooled.detail()::toString);
    }

    /** A host writes these itself, and starts none of them: a first value comes from a declaration or the initial. */
    @Test
    void a_value_nobody_declares_needs_an_initial(@TempDir Path dir) throws IOException {
        String holds = ".in(GreetingValue.Holder.VALUES).holds(%s.class, %s).because(\"why\")";
        for (List<String> each : List.of(List.of("java.time.DayOfWeek", "java.time.DayOfWeek.MONDAY"),
                List.of("String", "\"a\""), List.of("Integer", "1"), List.of("java.util.List", "List.of()"))) {
            CheckResult missing = managed(dir, method("CLOCK") + holds.formatted(each.getFirst(), "null"));
            assertEquals(Status.FAIL, missing.status(), each::toString);
            assertTrue(missing.detail().getFirst().contains("has no initial value"), missing.detail()::toString);
            CheckResult given = managed(dir, method("CLOCK") + holds.formatted(each.getFirst(), each.getLast()));
            assertEquals(Status.PASS, given.status(), given.detail()::toString);
        }
    }

    /** With its arguments a container starts empty: {@code List.of()}. */
    @Test
    void a_generic_container_needs_no_initial(@TempDir Path dir) throws IOException {
        String plugin = managing(method("CLOCK") + ".in(GreetingValue.Holder.VALUES).startsAs(GoodPlugin::none)"
                + ".because(\"why\")").replace(TYPES, "public static List<String> none() { return null; } " + TYPES);
        CheckResult managed = result(PluginValidator.validate(subject(dir, GOOD_POM, plugin, GOOD_API)), Check.MANAGED);
        assertEquals(Status.PASS, managed.status(), managed.detail()::toString);

        // An entry has a key and a value, so there is no empty one.
        CheckResult entry = result(PluginValidator.validate(subject(dir, GOOD_POM, plugin.replace(
                "List<String> none()", "java.util.Map.Entry<String, String> none()"), GOOD_API)), Check.MANAGED);
        assertEquals(Status.FAIL, entry.status());
        assertTrue(entry.detail().getFirst().contains("has no initial value"), entry.detail()::toString);
    }

    /** The one rule for a number, a part or a managed value: a literal of {@code java.lang}. */
    @Test
    void a_number_with_no_literal_cannot_be_written(@TempDir Path dir) throws IOException {
        CheckResult managed = managed(dir, method("CLOCK") + ".in(GreetingValue.Holder.VALUES)"
                + ".holds(java.math.BigDecimal.class, java.math.BigDecimal.ONE).because(\"why\")");
        assertEquals(Status.FAIL, managed.status());
        assertTrue(managed.detail().getFirst().contains("no loaded plugin declares"), managed.detail()::toString);
    }

    /** An {@code assert} of the plugin's own ends in the report, as any other throw of it does. */
    @Test
    void an_assertion_error_is_a_finding(@TempDir Path dir) throws IOException {
        String thrown = "if (true) throw new AssertionError(\"boom\"); ";
        CheckResult palette = result(PluginValidator.validate(subject(dir, GOOD_POM, GOOD_PLUGIN.replace(
                "return PaletteSteps.of()", thrown + "return PaletteSteps.of()"), GOOD_API)), Check.PALETTE);
        assertEquals(Status.FAIL, palette.status());
        assertTrue(palette.detail().getFirst().contains("boom"), palette.detail()::toString);

        List<CheckResult> results = PluginValidator.validate(subject(dir, GOOD_POM, managing(method("GREETING")
                + ".in(GreetingValue.Holder.VALUES).holds(Greeting.class, null).because(\"why\")").replace(
                "return new Greeting(\"world\", 1);", thrown + "return new Greeting(\"world\", 1);"), GOOD_API));
        for (Check check : List.of(Check.TYPES, Check.MANAGED)) {
            assertEquals(Status.FAIL, result(results, check).status(), check::toString);
            assertTrue(result(results, check).detail().getFirst().contains("boom"), result(results, check)::toString);
        }
    }

    /** {@code GreetingType} answering a null {@code fresh()} and {@code freshCall()} as {@code body}. */
    private static String startingAsCall(String body) {
        return GOOD_PLUGIN.replace(
                "@Override public Greeting fresh() { return new Greeting(\"world\", 1); }",
                "@Override public Greeting fresh() { return null; }"
                        + " @Override public java.lang.reflect.Method freshCall() {"
                        + " try { " + body + " } catch (NoSuchMethodException e) { throw new IllegalStateException(e); } }"
                        + " public static Greeting last() { return new Greeting(\"last\", 1); }"
                        + " public Greeting mine() { return null; }");
    }

    /**
     * The contract's exception, and the SDK's case: a type whose fresh form is a call the bot evaluates
     * answers {@code freshCall()} and a null {@code fresh()}. The first real SDK validation refused six of
     * its types for exactly this before the check knew it.
     */
    @Test
    void a_type_that_starts_as_a_call_passes(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM,
                startingAsCall("return GreetingType.class.getMethod(\"last\");"), GOOD_API);
        CheckResult types = result(PluginValidator.validate(subject), Check.TYPES);
        assertEquals(Status.PASS, types.status(), types::toString);
    }

    /** A fresh call the host could not write — here an instance method — is refused, never thrown. */
    @Test
    void a_fresh_call_of_the_wrong_shape_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM,
                startingAsCall("return GreetingType.class.getMethod(\"mine\");"), GOOD_API);
        CheckResult types = result(PluginValidator.validate(subject), Check.TYPES);
        assertEquals(Status.FAIL, types.status());
        assertTrue(types.detail().getFirst().contains("is not public static"), types.detail()::toString);
    }

    @Test
    void a_fresh_call_with_arguments_or_another_type_is_named() throws NoSuchMethodException {
        assertEquals("takes parameters; the host writes the call with no arguments",
                TypesCheck.freshCallProblem(String.class.getMethod("valueOf", int.class), "java.lang.String"));
        assertEquals("returns java.lang.String, not p.Greeting",
                TypesCheck.freshCallProblem(System.class.getMethod("lineSeparator"), "p.Greeting"));
    }

    /** Every shape a factory comes in, and the ones that are wrong. */
    public static final class Made {
        public Made(String who, int times) {}
        Made(int hidden) {}
        public static Made of(String who, int times) { return new Made(who, times); }
        public static Object loose(String who, int times) { return null; }
        public static String other(String who, int times) { return who; }
        public static Made many(String... names) { return null; }
        public Made again(int times) { return this; }
    }

    @Test
    void a_sound_factory_passes() throws NoSuchMethodException {
        assertNull(TypesCheck.factoryProblem(Made.class.getConstructor(String.class, int.class),
                Made.class, List.of(String.class, int.class)));
        assertNull(TypesCheck.factoryProblem(Made.class.getMethod("of", String.class, int.class),
                Made.class, List.of(String.class, int.class)));
        assertNull(TypesCheck.factoryProblem(Made.class.getMethod("loose", String.class, int.class),
                Made.class, List.of(String.class, int.class)), "a supertype return is how Source.current() reads");
        assertNull(TypesCheck.factoryProblem(Made.class.getMethod("many", String[].class),
                Made.class, List.of(String.class)), "a varargs tail repeats the last part");
        assertNull(TypesCheck.factoryProblem(Made.class.getMethod("again", int.class),
                Made.class, List.of(Made.class, int.class)), "part 0 is the receiver");
    }

    @Test
    void a_factory_of_the_wrong_shape_is_named() throws NoSuchMethodException {
        assertEquals("is not public; a bot calls it",
                TypesCheck.factoryProblem(Made.class.getDeclaredConstructor(int.class),
                        Made.class, List.of(int.class)));
        assertEquals("takes [java.lang.String, int], where componentTypes() declares [int]",
                TypesCheck.factoryProblem(Made.class.getMethod("of", String.class, int.class),
                        Made.class, List.of(int.class)));
        assertEquals("returns java.lang.String, which a " + Made.class.getName() + " is not",
                TypesCheck.factoryProblem(Made.class.getMethod("other", String.class, int.class),
                        Made.class, List.of(String.class, int.class)));
        assertEquals("is an instance method of " + Made.class.getName()
                        + ", so part 0 is its receiver, and part 0 is a java.lang.String",
                TypesCheck.factoryProblem(Made.class.getMethod("again", int.class),
                        Made.class, List.of(String.class, int.class)));
    }

    /**
     * A varargs tail repeats the last part, so a fresh value may answer any number of them — the SDK's
     * {@code Combo.of(Key...)} answers two for Ctrl+S, and the release gate refused it for that.
     */
    @Test
    void a_varargs_factory_takes_any_number_of_its_last_part() throws NoSuchMethodException {
        var many = Made.class.getMethod("many", String[].class);
        assertNull(TypesCheck.partsProblem(many, List.of(String.class), List.of("a", "b")));
        assertNull(TypesCheck.partsProblem(many, List.of(String.class), List.of("a")));
        assertNull(TypesCheck.partsProblem(many, List.of(String.class), List.of()));
        assertEquals("part 1 is a java.lang.Integer, where componentTypes() declares java.lang.String",
                TypesCheck.partsProblem(many, List.of(String.class), List.of("a", 1)));
    }

    @Test
    void a_fixed_factory_takes_one_part_per_kind() throws NoSuchMethodException {
        var of = Made.class.getMethod("of", String.class, int.class);
        assertNull(TypesCheck.partsProblem(of, List.of(String.class, int.class), List.of("a", 1)));
        assertEquals("components(fresh()) answered 1 part(s), where componentTypes() declares 2",
                TypesCheck.partsProblem(of, List.of(String.class, int.class), List.of("a")));
    }

    /** A plugin's component type whose factory does not fit is refused through TYPES, never thrown. */
    @Test
    void a_component_type_with_a_bad_factory_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM, GOOD_PLUGIN.replace(
                "@Override public List<Class<?>> componentTypes() { return List.of(String.class, int.class); }",
                "@Override public List<Class<?>> componentTypes() { return List.of(String.class, int.class); }"
                        + " @Override public java.lang.reflect.Executable factory() {"
                        + " try { return String.class.getMethod(\"valueOf\", int.class); }"
                        + " catch (NoSuchMethodException e) { throw new IllegalStateException(e); } }"),
                GOOD_API);
        CheckResult types = result(PluginValidator.validate(subject), Check.TYPES);
        assertEquals(Status.FAIL, types.status());
        assertTrue(types.detail().getFirst().contains("factory()"), types.detail()::toString);
    }

    /**
     * A plugin carried only because the judged one depends on it answers for its own soundness under its
     * own entry — the SDK must not be refused for plugin-basics' types.
     */
    @Test
    void a_plugin_that_is_not_judged_is_not_asked_for_a_fresh_value(@TempDir Path dir) throws IOException {
        Path classes = compile(dir,
                GOOD_PLUGIN.replace("return new Greeting(\"world\", 1);", "return null;"), GOOD_API);
        PluginSubject subject = PluginSubject.local(declare(classes, "p.GoodPlugin"), null)
                .about(new PluginCoordinate("com.example", "someone-else"));
        assertEquals(Status.PASS, result(PluginValidator.validate(subject), Check.TYPES).status());
    }

    /** Its palette and its editors are its own entry's to answer for too. */
    @Test
    void a_plugin_that_is_not_judged_is_not_asked_for_its_palette_or_editors(@TempDir Path dir) throws IOException {
        Path classes = compile(dir, """
                package p;
                import com.botmaker.plugin.api.DeclaredPlugin;
                import com.botmaker.plugin.api.EditorHolder;
                import com.botmaker.plugin.api.PaletteHolder;
                import com.botmaker.plugin.api.StudioPlugin;
                import com.botmaker.plugin.api.palette.PaletteSteps;
                import com.botmaker.plugin.api.slot.SlotEditor;
                import java.util.List;
                public final class GoodPlugin extends DeclaredPlugin {
                    public GoodPlugin() {
                        super(StudioPlugin.declare().palette(Palette.class).editors(Editors.class));
                    }
                    public static final class Palette implements PaletteHolder {
                        @Override public PaletteSteps palette() { throw new IllegalStateException("palette"); }
                    }
                    public static final class Editors implements EditorHolder {
                        @Override public List<SlotEditor> editors() { throw new IllegalStateException("editors"); }
                    }
                }
                """);
        PluginSubject judged = PluginSubject.local(declare(classes, "p.GoodPlugin"), null);
        PluginSubject other = judged.about(new PluginCoordinate("com.example", "someone-else"));
        for (Check check : List.of(Check.PALETTE, Check.EDITORS)) {
            assertEquals(Status.FAIL, result(PluginValidator.validate(judged, true), check).status(), check::toString);
            CheckResult unasked = result(PluginValidator.validate(other, true), check);
            assertEquals(Status.PASS, unasked.status(), unasked.detail()::toString);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // pom scopes
    // ------------------------------------------------------------------------------------------------

    /**
     * A {@code compile} contract passes since 2026-09-23: a bot writes {@code @Param} and a plugin's managed mark,
     * so the SDK hands the contract on, and the loader is parent-first for it whatever the scope.
     */
    @Test
    void a_contract_at_compile_scope_passes(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM.replace("<scope>provided</scope>", ""));
        CheckResult scopes = result(PluginValidator.validate(subject), Check.POM_SCOPES);
        assertEquals(Status.PASS, scopes.status(), scopes::toString);
        assertTrue(scopes.detail().getFirst().contains("contract compile"), scopes.detail()::toString);
    }

    @Test
    void a_contract_at_runtime_scope_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM.replace("<scope>provided</scope>", "<scope>runtime</scope>"));
        CheckResult scopes = result(PluginValidator.validate(subject), Check.POM_SCOPES);
        assertEquals(Status.FAIL, scopes.status());
        assertTrue(scopes.detail().getFirst().contains("`provided` or `compile`"), scopes.detail()::toString);
    }

    @Test
    void a_toolkit_that_is_provided_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM.replace(
                "<artifactId>botmaker-plugin-toolkit</artifactId>",
                "<artifactId>botmaker-plugin-toolkit</artifactId><scope>provided</scope>"));
        CheckResult scopes = result(PluginValidator.validate(subject), Check.POM_SCOPES);
        assertEquals(Status.FAIL, scopes.status());
        assertTrue(scopes.detail().getFirst().contains("must not"), scopes.detail()::toString);
    }

    @Test
    void a_pom_that_does_not_declare_the_contract_at_all_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>g</groupId><artifactId>a</artifactId><version>1</version>
                </project>
                """);
        assertEquals(Status.FAIL, result(PluginValidator.validate(subject), Check.POM_SCOPES).status());
    }

    @Test
    void an_artifact_id_without_the_plugin_suffix_fails(@TempDir Path dir) throws IOException {
        CheckResult name = result(PluginValidator.validate(subject(dir,
                GOOD_POM.replace("good-plugin", "good"))), Check.NAME);
        assertEquals(Status.FAIL, name.status());
        assertTrue(name.detail().getFirst().contains("good-plugin"), name.detail()::toString);
    }

    @Test
    void the_suffix_alone_is_no_name(@TempDir Path dir) throws IOException {
        assertEquals(Status.FAIL, result(PluginValidator.validate(subject(dir,
                GOOD_POM.replace("good-plugin", "-plugin"))), Check.NAME).status());
    }

    @Test
    void no_pom_at_all_is_a_skip_rather_than_a_failure(@TempDir Path dir) throws IOException {
        Path classes = compile(dir, GOOD_PLUGIN, GOOD_API);
        List<CheckResult> results = PluginValidator.validate(
                PluginSubject.local(declare(classes, "p.GoodPlugin"), null));
        assertEquals(Status.SKIP, result(results, Check.POM_SCOPES).status());
        assertFalse(results.stream().anyMatch(CheckResult::failed), () -> render(results));
    }

    // ------------------------------------------------------------------------------------------------
    // plugin deps
    // ------------------------------------------------------------------------------------------------

    /**
     * The mistake that has shipped three times: {@code optional} on the toolkit.
     *
     * <p>It is not a scope, which is why it is not {@link Check#POM_SCOPES}. The jar builds, every test in
     * the plugin's own build passes, and this very validator passes over a working copy — because an
     * {@code optional} dependency <em>is</em> on its own project's classpath. What it is not is on any
     * <em>consumer's</em>, and the first consumer is the host that loads the plugin.
     */
    @Test
    void a_toolkit_that_is_optional_fails(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM.replace(
                "<artifactId>botmaker-plugin-toolkit</artifactId>",
                "<artifactId>botmaker-plugin-toolkit</artifactId><optional>true</optional>"));
        List<CheckResult> results = PluginValidator.validate(subject);
        CheckResult deps = result(results, Check.PLUGIN_DEPS);
        assertEquals(Status.FAIL, deps.status());
        assertTrue(deps.detail().getFirst().contains("optional"), deps.detail()::toString);
        // And the scope check is unmoved by it — the two ask different questions of the same element.
        assertEquals(Status.PASS, result(results, Check.POM_SCOPES).status());
    }

    /** The toolkit under the groupId it had until 2026-10-05 is the toolkit, held to the same two rules. */
    @Test
    void a_toolkit_of_the_retired_group_is_held_to_the_same_rules(@TempDir Path dir) throws IOException {
        String retired = GOOD_POM.replaceAll("com\\.github\\.BotMakerDev(</groupId>\\s*"
                + "<artifactId>botmaker-plugin-toolkit</artifactId>)", "com.github.LiQiyeDev$1<scope>provided</scope>"
                + "<optional>true</optional>");
        assertTrue(retired.contains("LiQiyeDev"), retired);
        List<CheckResult> results = PluginValidator.validate(subject(dir, retired));
        assertEquals(Status.FAIL, result(results, Check.POM_SCOPES).status(), () -> render(results));
        assertEquals(Status.FAIL, result(results, Check.PLUGIN_DEPS).status(), () -> render(results));
    }

    /** A plugin that uses no toolkit widget has nothing here to get wrong. */
    @Test
    void a_pom_with_no_toolkit_passes_plugin_deps(@TempDir Path dir) throws IOException {
        PluginSubject subject = subject(dir, GOOD_POM.replaceAll(
                "(?s)<dependency>\\s*<groupId>com.github.BotMakerDev</groupId>\\s*"
                        + "<artifactId>botmaker-plugin-toolkit</artifactId>.*?</dependency>", ""));
        assertEquals(Status.PASS, result(PluginValidator.validate(subject), Check.PLUGIN_DEPS).status());
    }

    // ------------------------------------------------------------------------------------------------
    // pickers
    // ------------------------------------------------------------------------------------------------

    /** A type its plugin declares but does not draw. */
    private static final String PLAIN_PLUGIN = """
            package p;
            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.TypeHolder;
            import com.botmaker.plugin.api.value.PluginType;
            import java.util.List;
            public final class PlainPlugin extends DeclaredPlugin {
                public PlainPlugin() { super(StudioPlugin.declare().types(Types.class)); }
                public static final class Types implements TypeHolder {
                    @Override public List<PluginType<?>> types() { return List.of(new PlainType()); }
                }
                public static final class Plain {}
                public static final class PlainType implements PluginType<Plain> {
                    @Override public Class<Plain> type() { return Plain.class; }
                    @Override public Plain fresh() { return new Plain(); }
                }
            }
            """;

    /** Another plugin that draws the plain type through a slot editor of its own. */
    private static final String DRAWER_PLUGIN = """
            package p;
            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.EditorHolder;
            import com.botmaker.plugin.api.slot.SlotEditor;
            import java.util.List;
            public final class DrawerPlugin extends DeclaredPlugin {
                public DrawerPlugin() {
                    super(StudioPlugin.declare().editors(Editors.class));
                }
                public static final class Editors implements EditorHolder {
                    @Override public List<SlotEditor> editors() {
                        return List.of(SlotEditor.forType(PlainPlugin.Plain.class).draw(() -> ctx -> null));
                    }
                }
            }
            """;

    /** A plugin whose only editor throws when asked. */
    private static final String THROWING_DRAWER = """
            package p;
            import com.botmaker.plugin.api.DeclaredPlugin;
            import com.botmaker.plugin.api.StudioPlugin;
            import com.botmaker.plugin.api.EditorHolder;
            import com.botmaker.plugin.api.slot.SlotEditor;
            import java.util.List;
            public final class ThrowingDrawer extends DeclaredPlugin {
                public ThrowingDrawer() {
                    super(StudioPlugin.declare().editors(Editors.class));
                }
                public static final class Editors implements EditorHolder {
                    @Override public List<SlotEditor> editors() {
                        return List.of(SlotEditor.when(ctx -> { throw new IllegalStateException("boom"); })
                                .draw(() -> ctx -> null));
                    }
                }
            }
            """;

    @Test
    void a_type_its_owner_draws_has_a_picker(@TempDir Path dir) throws IOException {
        CheckResult pickers = result(PluginValidator.validate(subject(dir, GOOD_POM)), Check.PICKERS);
        assertEquals(Status.PASS, pickers.status(), pickers::toString);
    }

    @Test
    void a_type_nobody_draws_fails(@TempDir Path dir) throws IOException {
        CheckResult pickers = result(PluginValidator.validate(loose(dir, "p.PlainPlugin", PLAIN_PLUGIN)),
                Check.PICKERS);
        String detail = String.join("\n", pickers.detail());
        assertEquals(Status.FAIL, pickers.status());
        assertTrue(detail.contains("p.PlainPlugin$Plain has no picker: implement EditableType, or depend"
                + " on a plugin that draws it"), detail);
    }

    @Test
    void a_type_another_plugin_draws_passes_and_names_it(@TempDir Path dir) throws IOException {
        CheckResult pickers = result(PluginValidator.validate(loose(dir, "p.PlainPlugin\np.DrawerPlugin",
                PLAIN_PLUGIN, DRAWER_PLUGIN)), Check.PICKERS);
        String detail = String.join("\n", pickers.detail());
        assertEquals(Status.PASS, pickers.status(), detail);
        assertTrue(detail.contains("p.DrawerPlugin"), detail);
    }

    @Test
    void a_throwing_predicate_is_not_a_picker(@TempDir Path dir) throws IOException {
        CheckResult pickers = result(PluginValidator.validate(loose(dir, "p.PlainPlugin\np.ThrowingDrawer",
                PLAIN_PLUGIN, THROWING_DRAWER)), Check.PICKERS);
        assertEquals(Status.FAIL, pickers.status());
    }

    // ------------------------------------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------------------------------------

    /** Compiles {@code sources}, declares {@code plugins} (newline-separated) one per entry, and judges every one. */
    private static PluginSubject loose(Path dir, String plugins, String... sources) throws IOException {
        Path classes = compile(dir, sources);
        List<Path> classpath = declare(classes, plugins.split("\n"));
        Path pomFile = dir.resolve("pom.xml");
        Files.writeString(pomFile, GOOD_POM);
        return PluginSubject.local(classpath, pomFile);
    }

    /** {@link #GOOD_PLUGIN} moved to {@code p.plugin}, so that {@code p} is a package a bot names. */
    private static final String PLUGIN_APART = GOOD_PLUGIN.replace("package p;", "package p.plugin;\nimport p.Api;");

    /** {@code sources} beside {@link #PLUGIN_APART}, which the pom in its entry declares. */
    private static PluginSubject apart(Path dir, String... sources) throws IOException {
        return apartWith(dir, GOOD_POM, sources);
    }

    private static PluginSubject apartWith(Path dir, String pom, String... sources) throws IOException {
        List<String> all = new ArrayList<>(List.of(PLUGIN_APART));
        all.addAll(List.of(sources));
        Path classes = compile(dir, all.toArray(String[]::new));
        List<Path> classpath = declare(classes, "p.plugin.GoodPlugin");
        Path pomFile = dir.resolve("pom.xml");
        Files.writeString(pomFile, pom);
        return PluginSubject.local(classpath, pomFile);
    }

    private static PluginSubject subject(Path dir, String pom, String... sources) throws IOException {
        Path classes = compile(dir, sources.length == 0 ? new String[]{GOOD_PLUGIN, GOOD_API} : sources);
        List<Path> classpath = declare(classes, "p.GoodPlugin");
        Path pomFile = dir.resolve("pom.xml");
        Files.writeString(pomFile, pom);
        return PluginSubject.local(classpath, pomFile);
    }

    /**
     * Compiles the given sources against this test's own classpath.
     *
     * <p>{@code java.class.path} rather than a hand-built list: the fixture needs the contract, and the
     * contract is whatever version this build resolved. Naming a jar would make the test true of a build
     * nobody is running.
     */
    private static Path compile(Path dir, String... sources) throws IOException {
        return compileWith(dir, List.of(), sources);
    }

    /** {@link #compile}, with {@code more} on the classpath too: another jar a fixture's classes extend. */
    private static Path compileWith(Path dir, List<Path> more, String... sources) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assumeTrue(javac != null, "no javac in this JRE");
        Path src = Files.createDirectories(dir.resolve("src/p"));
        List<String> files = new ArrayList<>();
        for (String source : sources) {
            String name = source.replaceFirst("(?s).*public (?:final|abstract) class (\\w+).*", "$1");
            Path file = src.resolve(name + ".java");
            Files.writeString(file, source);
            files.add(file.toString());
        }
        Path classes = Files.createDirectories(dir.resolve("classes"));
        List<String> cp = new ArrayList<>(more.stream().map(Path::toString).toList());
        cp.add(System.getProperty("java.class.path"));
        List<String> argv = new ArrayList<>(List.of(
                "-cp", String.join(File.pathSeparator, cp), "-d", classes.toString()));
        argv.addAll(files);
        // A failure, not an assumption: a fixture that stops compiling against the contract is this file
        // drifting from it, and skipping would report every check in it as green.
        assertEquals(0, javac.run(null, null, null, argv.toArray(String[]::new)),
                "the fixture does not compile against this build's contract");
        return classes;
    }

    /**
     * Each of {@code pluginClasses} (in package {@code p}) declared by a pom of its own, as its jar would carry it
     * ({@code com.example:<simple name less "Plugin", lower case>}): the first in {@code classes}, each other moved
     * with its nested classes into an entry of its own, since one jar is one plugin. The classpath, in that order.
     */
    private static List<Path> declare(Path classes, String... pluginClasses) throws IOException {
        List<Path> entries = new ArrayList<>();
        for (String pluginClass : pluginClasses) {
            String simple = pluginClass.substring(pluginClass.lastIndexOf('.') + 1);
            Path entry = classes;
            if (!entries.isEmpty()) {
                entry = Files.createDirectories(classes.resolveSibling(simple + "-classes"));
                Path to = Files.createDirectories(entry.resolve("p"));
                try (Stream<Path> files = Files.list(classes.resolve("p"))) {
                    for (Path file : files.filter(f -> f.getFileName().toString().equals(simple + ".class")
                            || f.getFileName().toString().startsWith(simple + "$")).toList()) {
                        Files.move(file, to.resolve(file.getFileName()));
                    }
                }
            }
            String artifact = simple.replace("Plugin", "").toLowerCase(Locale.ROOT);
            Path pom = entry.resolve("META-INF/maven/com.example/" + artifact + "/pom.xml");
            Files.createDirectories(pom.getParent());
            Files.writeString(pom, "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0"
                    + "</modelVersion><groupId>com.example</groupId><artifactId>" + artifact + "</artifactId>"
                    + "<version>0.1.0</version><name>" + simple + "</name><properties><botmaker.plugin>"
                    + pluginClass + "</botmaker.plugin></properties></project>");
            entries.add(entry);
        }
        return entries;
    }

    private static CheckResult result(List<CheckResult> results, Check check) {
        return results.stream().filter(r -> r.check() == check).findFirst().orElseThrow();
    }

    private static CheckResult last(List<CheckResult> results) {
        return results.getLast();
    }

    private static String render(List<CheckResult> results) {
        StringBuilder out = new StringBuilder();
        results.forEach(r -> out.append(r).append(' ').append(r.detail()).append('\n'));
        return out.toString();
    }
}
