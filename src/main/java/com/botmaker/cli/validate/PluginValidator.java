// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.cli.project.Poms;
import com.botmaker.plugin.api.slot.SlotEditor;
import com.botmaker.plugin.api.StudioPlugin;
import com.botmaker.plugin.api.catalog.FacadeEntry;
import com.botmaker.plugin.api.catalog.MemberEntry;
import com.botmaker.plugin.api.catalog.MemberId;
import com.botmaker.plugin.api.catalog.PaletteCatalog;
import com.botmaker.plugin.api.value.EditableType;
import com.botmaker.plugin.api.value.PluginType;
import com.botmaker.plugin.host.ContractLinks;
import com.botmaker.plugin.host.LoadedPlugin;
import com.botmaker.plugin.host.PluginLoader;
import com.botmaker.plugin.host.PluginPoms;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.zip.ZipFile;

/**
 * Every {@link Check}, run once, over a {@link PluginSubject}.
 *
 * <p><b>This class is the reason {@code botmaker-cli}'s main artifact is a library.</b> It has two callers
 * in two repositories — the author's {@code botmaker plugin validate} and the plugin registry's CI on a pull
 * request — and they must reach the same verdict, because a submission that fails for a reason its author
 * could not have seen coming is exactly the experience the gate exists to prevent. So: no printing, no
 * {@code System.exit}, no process spawned, no network. Everything that resolves a coordinate or reads a
 * command line lives in {@code com.botmaker.cli} and hands the resolved facts in.
 *
 * <p><b>What a pass is not.</b> Every check here asks whether a plugin <em>works</em> — loads, offers a
 * clean catalog, collides with nobody. None of them asks whether it is <em>safe</em>: a plugin runs
 * arbitrary code in the host's process, and no amount of loading it proves anything about what it then does.
 * The registry is a curated index with a working gate, never a security boundary, and its README says so in
 * those words.
 */
public final class PluginValidator {

    /**
     * The two coordinates the platform's own rules are about.
     *
     * <p>Public because the checks are not their only reader: {@code plugin publish} composes a registry
     * entry that must not name either, and the registry's gate refuses one that does. Three spellings of
     * {@code botmaker-plugin-toolkit} in one module is how a rule comes to be enforced in two places and one
     * of them means something slightly different.
     */
    public static final String CONTRACT_GROUP = "com.github.BotMakerDev";
    public static final String CONTRACT_ARTIFACT = "botmaker-studio-api";
    public static final String TOOLKIT_ARTIFACT = "botmaker-plugin-toolkit";
    /** The parent a plugin's pom names, whose {@code dependencyManagement} pins the contract and the toolkit. */
    public static final String PARENT_ARTIFACT = "botmaker-plugin-parent";

    /**
     * The groupId the contract and the toolkit were published under until 2026-10-05. Never required, never
     * written; recognised wherever a coordinate must <i>not</i> appear, because Maven cannot tell the two
     * spellings are one artifact and a second copy of the contract is exactly what those refusals prevent.
     */
    public static final String RETIRED_CONTRACT_GROUP = "com.github.LiQiyeDev";

    /** Whether {@code groupId} is the contract's and the toolkit's, today's spelling or the retired one. */
    public static boolean contractGroup(String groupId) {
        return CONTRACT_GROUP.equals(groupId) || RETIRED_CONTRACT_GROUP.equals(groupId);
    }

    private PluginValidator() {
    }

    /**
     * Runs every check and reports each one, in {@link Check} order and always all of them.
     *
     * <p>A check whose predecessor made it unanswerable is a {@link Status#SKIP} with the reason, never a
     * second failure and never silence: a report that shrinks when things go wrong is a report that hides
     * how much it did not look at.
     */
    public static List<CheckResult> validate(PluginSubject subject) {
        return validate(subject, javafx());
    }

    /** {@link #validate(PluginSubject)}, told whether this classpath has JavaFX. */
    static List<CheckResult> validate(PluginSubject subject, boolean javafx) {
        List<CheckResult> results = new ArrayList<>();

        CheckResult classpath = checkClasspath(subject);
        results.add(classpath);
        if (classpath.failed()) {
            for (Check check : List.of(Check.CONTRACT_LINKS, Check.LOADS, Check.DECLARED, Check.HOLDERS,
                    Check.PALETTE, Check.TYPES, Check.MANAGED, Check.EDITORS, Check.PICKERS)) {
                results.add(CheckResult.skip(check, "the classpath did not resolve"));
            }
            results.add(NameCheck.run(subject));
            results.add(checkPomScopes(subject));
            results.add(checkPluginDeps(subject));
            results.add(CheckResult.skip(Check.PLUGIN_FILES, "the classpath did not resolve"));
            results.add(CheckResult.skip(Check.MIGRATIONS, "the classpath did not resolve"));
            results.add(CheckResult.skip(Check.REMOVALS, "the classpath did not resolve"));
            results.add(CheckResult.skip(Check.LIBRARY_REMOVALS, "the classpath did not resolve"));
            return List.copyOf(results);
        }
        results.add(checkContractLinks(subject));

        // One loader for every check that needs a loaded plugin. Opening it five times would be five
        // URLClassLoaders holding the same jars — and on Windows a held jar cannot be replaced, which is
        // the same reason PluginLoader is Closeable in the first place.
        PluginLoader.Loaded opened = PluginLoader.openReporting(
                subject.classpath().stream().map(Object::toString).toList());
        try (PluginLoader loaded = opened.loader()) {
            List<LoadedPlugin> found = loaded == null ? List.of() : loaded.plugins();
            List<StudioPlugin> plugins = found.stream().map(LoadedPlugin::plugin).toList();
            if (plugins.isEmpty()) {
                results.add(CheckResult.fail(Check.LOADS, Unloaded.why(subject.classpath(), opened.failures())));
                for (Check check : List.of(Check.DECLARED, Check.HOLDERS, Check.PALETTE, Check.TYPES,
                        Check.MANAGED, Check.EDITORS, Check.PICKERS)) {
                    results.add(CheckResult.skip(check, "nothing loaded"));
                }
            } else {
                // By identity: two plugins are two instances, and no plugin's equals decides which are judged.
                Set<StudioPlugin> judged = Collections.newSetFromMap(new IdentityHashMap<>());
                found.stream().filter(p -> subject.judges(p.coordinate())).forEach(p -> judged.add(p.plugin()));
                results.add(CheckResult.pass(Check.LOADS, plugins.size() + " plugin(s): " + String.join(", ",
                        found.stream().map(p -> p.coordinate().toString()).toList())));
                results.add(checkDeclared(found, opened.failures(), subject));
                results.add(checkHolders(plugins, judged, javafx));
                results.add(checkPalette(plugins, judged));
                Declared declared = Declared.read(plugins, judged, javafx);
                results.add(TypesCheck.run(declared));
                results.add(ManagedCheck.run(declared));
                results.add(checkEditors(plugins, judged, javafx));
                results.add(checkPickers(plugins, judged, javafx));
            }
        }

        results.add(NameCheck.run(subject));
        results.add(checkPomScopes(subject));
        results.add(checkPluginDeps(subject));
        results.add(checkPluginFiles(subject));
        results.add(checkMigrations(subject));
        results.add(checkRemovals(subject));
        results.add(checkLibraryRemovals(subject));
        return List.copyOf(results);
    }

    /** Whether every check either passed or was skipped for a reason that is not a failure. */
    public static boolean passed(List<CheckResult> results) {
        return results.stream().noneMatch(CheckResult::failed);
    }

    // -------------------------------------------------------------------------------------------------
    // 1 — classpath
    // -------------------------------------------------------------------------------------------------

    private static CheckResult checkClasspath(PluginSubject subject) {
        if (subject.classpath().isEmpty()) {
            return CheckResult.fail(Check.CLASSPATH, "the classpath is empty");
        }
        List<String> missing = subject.classpath().stream()
                .filter(path -> !Files.exists(path))
                .map(Object::toString)
                .toList();
        return missing.isEmpty()
                ? CheckResult.pass(Check.CLASSPATH, subject.classpath().size() + " entries")
                : CheckResult.fail(Check.CLASSPATH,
                        missing.stream().map(path -> "no such classpath entry: " + path).toList());
    }

    // -------------------------------------------------------------------------------------------------
    // 2 — contract links
    // -------------------------------------------------------------------------------------------------

    /**
     * Each entry declaring a plugin, read against the contract this build carries — the same reading
     * {@code PluginLoader} makes before it constructs one, so the refusal is seen here first.
     */
    private static CheckResult checkContractLinks(PluginSubject subject) {
        ClassLoader contract = StudioPlugin.class.getClassLoader();
        List<String> problems = new ArrayList<>();
        int plugins = 0;
        for (var entry : subject.classpath()) {
            if (!PluginPoms.declaresPlugin(entry)) continue;
            plugins++;
            List<ContractLinks.Link> missing = ContractLinks.missing(entry, contract);
            if (!missing.isEmpty()) {
                problems.add(entry.getFileName() + ": " + ContractLinks.mismatch(entry, missing).getMessage());
            }
        }
        return problems.isEmpty()
                ? CheckResult.pass(Check.CONTRACT_LINKS, plugins == 0
                        ? "no entry declares a plugin" : plugins + " plugin entr" + (plugins == 1 ? "y" : "ies") + " checked")
                : CheckResult.fail(Check.CONTRACT_LINKS, problems);
    }

    // -------------------------------------------------------------------------------------------------
    // 3 — declared
    // -------------------------------------------------------------------------------------------------

    /**
     * Every pom that names a plugin names one the loader took (2026-10-27): a jar with two declaring poms, a class
     * that is not a {@code public final} direct {@code DeclaredPlugin}, a coordinate twice — each is a plugin a host
     * would leave out, reported here even when another plugin on the classpath loaded. And when an entry says which
     * plugin it is about, the loaded plugin with that coordinate exists: the pom's {@code groupId:artifactId} is the
     * plugin's identity, so a jar declaring another one is not the entry's plugin.
     */
    private static CheckResult checkDeclared(List<LoadedPlugin> plugins, List<PluginLoader.PluginFailure> failures,
                                             PluginSubject subject) {
        List<String> problems = new ArrayList<>();
        for (PluginLoader.PluginFailure failure : failures) problems.add(failure.describe());
        if (subject.entry() != null && plugins.stream().noneMatch(p -> subject.judges(p.coordinate()))) {
            problems.add("no plugin on the classpath is " + subject.entry() + ": the poms declare "
                    + String.join(", ", plugins.stream().map(p -> p.coordinate().toString()).toList())
                    + ". A plugin is its pom's groupId:artifactId, so the pom must say the entry's");
        }
        return problems.isEmpty()
                ? CheckResult.pass(Check.DECLARED, String.join(", ", plugins.stream()
                        .map(p -> p.coordinate() + " (" + p.name() + ", " + p.plugin().getClass().getName() + ")")
                        .toList()))
                : CheckResult.fail(Check.DECLARED, problems);
    }

    // -------------------------------------------------------------------------------------------------
    // 3b — holders
    // -------------------------------------------------------------------------------------------------

    /**
     * Every surface of every judged plugin asked once, as a host asks it: each holder the declaration names is
     * built then, and a holder with no constructor taking no arguments, or one that throws, fails with the
     * holder's name (2026-10-28). The checks after this one ask only the surfaces they judge; the toolbar, the
     * run overlay, the overlay and the assistant are asked nowhere else.
     *
     * <p>A surface that cannot even be linked without JavaFX — this CLI has none — is listed as not asked, the
     * limit {@link #checkEditors} states, rather than blamed on the plugin.
     */
    private static CheckResult checkHolders(List<StudioPlugin> plugins, Set<StudioPlugin> judged, boolean javafx) {
        List<String> problems = new ArrayList<>();
        Set<String> unlinked = new LinkedHashSet<>();
        int asked = 0;
        for (StudioPlugin plugin : plugins) {
            if (!judged.contains(plugin)) continue;
            Map<String, Supplier<?>> surfaces = new LinkedHashMap<>();
            surfaces.put("types", plugin::types);
            surfaces.put("types (components)", plugin::componentTypes);
            surfaces.put("values", plugin::managedValues);
            surfaces.put("editors", plugin::slotEditors);
            surfaces.put("toolbar", plugin::toolbarItems);
            surfaces.put("runOverlay", plugin::runOverlayParts);
            surfaces.put("overlay", plugin::overlayPart);
            surfaces.put("assistant", plugin::assistantTools);
            surfaces.put("pools", plugin::pools);
            surfaces.put("palette", plugin::palette);
            for (Map.Entry<String, Supplier<?>> surface : surfaces.entrySet()) {
                Asked<?> answer = Asked.of(surface.getValue());
                if (!answer.failed()) {
                    asked++;
                } else if (answer.lacksJavaFx(javafx)) {
                    unlinked.add(surface.getKey());
                } else {
                    problems.add(safeId(plugin) + " ." + surface.getKey() + ": " + said(answer.threw()));
                }
            }
        }
        if (!problems.isEmpty()) return CheckResult.fail(Check.HOLDERS, problems);
        return CheckResult.pass(Check.HOLDERS, asked + " surface(s) answered" + (unlinked.isEmpty() ? ""
                : "; not asked, as they link JavaFX and this classpath has none: " + String.join(", ", unlinked)));
    }

    /** An exception's message, which the contract writes to be read, with its cause; an error by its class too. */
    private static String said(Throwable threw) {
        if (!(threw instanceof RuntimeException)) return threw.toString();
        return threw.getMessage() + (threw.getCause() == null ? "" : " (" + threw.getCause() + ")");
    }

    // -------------------------------------------------------------------------------------------------
    // 4 — palette
    // -------------------------------------------------------------------------------------------------

    /** The judged plugins' palettes; another plugin's on the classpath is its own entry's to answer for. */
    private static CheckResult checkPalette(List<StudioPlugin> plugins, Set<StudioPlugin> judged) {
        List<String> problems = new ArrayList<>();
        int facades = 0;
        int members = 0;
        for (StudioPlugin plugin : plugins) {
            if (!judged.contains(plugin)) continue;
            Asked<PaletteCatalog> asked = Asked.of(plugin::catalog);
            if (asked.failed()) {
                problems.add(safeId(plugin) + "#catalog() threw " + asked.threw());
                continue;
            }
            PaletteCatalog catalog = asked.answer();
            if (catalog == null) {
                problems.add(safeId(plugin) + "#catalog() returned null; a plugin offering nothing returns"
                        + " PaletteCatalog.empty()");
                continue;
            }
            catalog.problems().forEach(problem -> problems.add(safeId(plugin) + ": " + problem));
            for (FacadeEntry facade : catalog.facades()) {
                facades++;
                for (MemberEntry member : facade.members()) {
                    members++;
                    // A catalog entry naming a member that no longer exists is the failure the deleted
                    // annotation processor made a javac error. It is checked here rather than assumed
                    // because nothing has made it a compile error since 2026-08-27: members are
                    // DISCOVERED by reflection, so a catalog is only ever as true as the jar it was built
                    // from — and this subject's jar is the one being submitted.
                    if (!resolves(member.id())) {
                        problems.add(safeId(plugin) + ": " + member.id()
                                + " does not resolve to a public member of its facade");
                    }
                }
            }
        }
        return problems.isEmpty()
                ? CheckResult.pass(Check.PALETTE, facades + " facade(s), " + members + " member(s)")
                : CheckResult.fail(Check.PALETTE, problems);
    }

    private static boolean resolves(MemberId id) {
        try {
            for (Method method : id.declaringClass().getDeclaredMethods()) {
                if (Modifier.isPublic(method.getModifiers()) && MemberId.of(method).equals(id)) {
                    return true;
                }
            }
            return false;
        } catch (LinkageError e) {
            return false;
        }
    }

    // -------------------------------------------------------------------------------------------------
    // 5 — types and managed values: TypesCheck, ManagedCheck
    // -------------------------------------------------------------------------------------------------

    private static boolean javafx() {
        try {
            Class.forName("javafx.scene.Node");
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    // -------------------------------------------------------------------------------------------------
    // 6 — editors
    // -------------------------------------------------------------------------------------------------

    /**
     * {@code slotEditors()} builds, and every predicate answers both shapes without throwing.
     *
     * <p><b>The predicate is checked and the node is not, which is narrower than it looks and is a real
     * limitation.</b> Building a node needs a live JavaFX toolkit, and this CLI ships as one jar for every
     * OS precisely by not carrying JavaFX — so where JavaFX is absent this check does what it can and says
     * what it did not do. Even reaching {@code slotEditors()} needs {@code javafx.scene.Node} on the
     * classpath, because an editor written as a lambda links its {@code (ValueContext)Node} method type when
     * the list is built; without it the whole check skips.
     *
     * <p>The half that is checked is the half that decides <em>which</em> editor a slot gets, and a
     * predicate that throws takes down every editor after it in the merge. The half that is not is seen the
     * first time anybody clicks the slot — which is what {@code botmaker plugin run} is for.
     *
     * <p>Only the judged plugins' editors: another plugin's is its own entry's to answer for.
     */
    private static CheckResult checkEditors(List<StudioPlugin> plugins, Set<StudioPlugin> judged, boolean javafx) {
        if (!javafx) {
            return CheckResult.skip(Check.EDITORS, "no JavaFX on this classpath, so a plugin's editor list"
                    + " cannot even be linked. Run `botmaker plugin run` to see the editors draw, or put"
                    + " javafx-controls on the classpath to check the predicates here");
        }
        List<String> problems = new ArrayList<>();
        int editors = 0;
        for (StudioPlugin plugin : plugins) {
            if (!judged.contains(plugin)) continue;
            Asked<List<SlotEditor>> asked = Asked.of(plugin::slotEditors);
            if (asked.failed()) {
                problems.add(safeId(plugin) + "#slotEditors() threw " + asked.threw());
                continue;
            }
            List<SlotEditor> list = asked.answer();
            if (list == null) {
                problems.add(safeId(plugin) + "#slotEditors() returned null; return List.of()");
                continue;
            }
            for (int i = 0; i < list.size(); i++) {
                SlotEditor editor = list.get(i);
                if (editor == null) {
                    problems.add(safeId(plugin) + ": slotEditors()[" + i + "] is null");
                    continue;
                }
                editors++;
                // Both shapes, because an editor chosen by the CALL must decline the Parameters row and an
                // editor chosen by the TYPE must claim it: whichever this one is, one of these two asks it
                // the question it was not written for, and that is where a predicate throws.
                problems.addAll(answers(plugin, i, editor));
            }
        }
        return problems.isEmpty() ? CheckResult.pass(Check.EDITORS, editors + " editor(s)")
                : CheckResult.fail(Check.EDITORS, problems);
    }

    private static List<String> answers(StudioPlugin plugin, int index, SlotEditor editor) {
        List<String> problems = new ArrayList<>();
        Asked<Boolean> slot = Asked.of(() -> editor.matches(StubContexts.slot(String.class, 0)));
        if (slot.failed()) {
            problems.add(safeId(plugin) + ": slotEditors()[" + index + "].matches threw on a slot: " + slot.threw());
        }
        Asked<Boolean> row = Asked.of(() -> editor.matches(StubContexts.row(String.class)));
        if (row.failed()) {
            problems.add(safeId(plugin) + ": slotEditors()[" + index + "].matches threw on a Parameters row"
                    + " (a row has no call behind it, so it has no enclosingExecutable()/argIndex()): " + row.threw());
        }
        return problems;
    }

    // -------------------------------------------------------------------------------------------------
    // 7 — pickers
    // -------------------------------------------------------------------------------------------------

    /**
     * Every type a judged plugin declares has a picker: its own ({@code EditableType}), or another plugin's
     * {@code SlotEditor} that claims a row of that type — an alternative the user settles with <i>Edit
     * with</i>. Asked with {@code matches} alone, so no JavaFX toolkit is started; a predicate that throws is not
     * a picker, and {@link Check#EDITORS} reports the throw.
     */
    private static CheckResult checkPickers(List<StudioPlugin> plugins, Set<StudioPlugin> judges, boolean javafx) {
        if (!javafx) {
            return CheckResult.skip(Check.PICKERS, "no JavaFX on this classpath, so neither a declared type nor a"
                    + " slot editor can be linked. Put javafx-controls on the classpath to check that every type"
                    + " has a picker");
        }
        Map<SlotEditor, String> drawers = new LinkedHashMap<>();
        for (StudioPlugin plugin : plugins) {
            // EDITORS reports a list that throws; one that cannot be built draws nothing here.
            List<SlotEditor> offered = Asked.of(plugin::slotEditors).answer();
            if (offered == null) continue;
            for (SlotEditor editor : offered) if (editor != null) drawers.put(editor, safeId(plugin));
        }
        List<String> problems = new ArrayList<>();
        List<String> borrowed = new ArrayList<>();
        int own = 0;
        for (StudioPlugin plugin : plugins) {
            String id = safeId(plugin);
            if (!judges.contains(plugin)) continue;
            List<PluginType<?>> types = Asked.of(plugin::types).answer();
            if (types == null) continue;   // TYPES reports it
            for (PluginType<?> type : types) {
                if (type == null) continue;
                if (type instanceof EditableType<?>) {
                    own++;
                    continue;
                }
                Class<?> cls = Asked.<Class<?>>of(type::type).answer();
                if (cls == null) continue;   // TYPES reports it
                String drawer = drawerOf(cls, drawers);
                if (drawer != null) {
                    borrowed.add(cls.getSimpleName() + " (drawn by " + drawer + ")");
                } else {
                    problems.add(id + ": " + cls.getName()
                            + " has no picker: implement EditableType, or depend on a plugin that draws it");
                }
            }
        }
        if (!problems.isEmpty()) return CheckResult.fail(Check.PICKERS, problems);
        return CheckResult.pass(Check.PICKERS, own + " drawn by their owner"
                + (borrowed.isEmpty() ? "" : "; " + String.join(", ", borrowed)));
    }

    /** The id of the first plugin whose slot editor claims a row of {@code cls}, or {@code null}. */
    private static String drawerOf(Class<?> cls, Map<SlotEditor, String> drawers) {
        for (Map.Entry<SlotEditor, String> each : drawers.entrySet()) {
            // One that throws is not a picker; EDITORS reports the throw.
            Asked<Boolean> claims = Asked.of(() -> each.getKey().matches(StubContexts.row(cls)));
            if (!claims.failed() && claims.answer()) return each.getValue();
        }
        return null;
    }

    // -------------------------------------------------------------------------------------------------
    // 8 — pom scopes
    // -------------------------------------------------------------------------------------------------

    /**
     * The contract is on the compile classpath and the toolkit is not {@code provided}.
     *
     * <p><b>A {@code compile} contract is accepted since 2026-09-23.</b> It was refused because a second
     * copy of the boundary types would be two {@code Class} objects with one name — but
     * {@code PluginLoader} is parent-first for {@code com.botmaker.plugin.api.**}, so the copy on a plugin's
     * classpath is never the one loaded, and the refusal guarded against something the loader already makes
     * impossible. It started to matter when {@code @Param} and {@code @Managed} moved into the contract: a
     * bot writes them on its own fields, so a plugin whose jar a bot compiles against — the SDK — has to
     * hand the contract on, and {@code provided} is not transitive. Every other scope still fails, since
     * nothing but those two puts the contract where a plugin's source can name it.
     *
     * <p>A {@code provided}-scoped toolkit is simply absent at load time, because the host does not have one
     * to provide: {@code botmaker-studio} must never depend on the toolkit, or two plugins could not hold two
     * versions of it.
     */
    private static CheckResult checkPomScopes(PluginSubject subject) {
        if (subject.pom() == null) {
            return CheckResult.skip(Check.POM_SCOPES, "no pom.xml to read");
        }
        List<Poms.Dependency> declared;
        try {
            declared = Poms.dependencies(subject.pom());
        } catch (Exception e) {
            return CheckResult.fail(Check.POM_SCOPES, "cannot read " + subject.pom() + ": " + e.getMessage());
        }
        List<String> problems = new ArrayList<>();
        Poms.Dependency contract = Poms.find(declared, CONTRACT_GROUP, CONTRACT_ARTIFACT).orElse(null);
        if (contract == null && Poms.find(declared, RETIRED_CONTRACT_GROUP, CONTRACT_ARTIFACT).isPresent()) {
            problems.add("the contract is declared as " + RETIRED_CONTRACT_GROUP + ":" + CONTRACT_ARTIFACT
                    + ", its groupId before 2026-10-05; declare " + CONTRACT_GROUP + ":" + CONTRACT_ARTIFACT
                    + " instead (and the toolkit likewise). Maven treats the two as different artifacts, so a"
                    + " host would load two contracts");
        } else if (contract == null) {
            problems.add("no dependency on " + CONTRACT_GROUP + ":" + CONTRACT_ARTIFACT
                    + "; a plugin implements the contract, so it must declare it");
        } else if (!"provided".equals(scope(contract)) && !"compile".equals(scope(contract))) {
            problems.add(CONTRACT_ARTIFACT + " is declared at scope '" + scope(contract)
                    + "'; it must be `provided` or `compile`, the two scopes a plugin's own source compiles"
                    + " against. `provided` for a plugin nothing else builds on, `compile` for one a bot"
                    + " compiles against, since a bot writes the contract's @Param and the plugin's managed"
                    + " marker");
        }
        Poms.Dependency toolkit = toolkit(declared);
        if (toolkit != null && "provided".equals(toolkit.scope())) {
            problems.add(TOOLKIT_ARTIFACT + " is declared `provided`; it must not be. The toolkit is resolved"
                    + " onto the PLUGIN's classloader — the host does not have one to provide, because"
                    + " botmaker-studio must never depend on it");
        }
        return problems.isEmpty()
                ? CheckResult.pass(Check.POM_SCOPES, "contract " + scope(contract)
                        + (toolkit == null ? ", no toolkit" : ", toolkit " + scope(toolkit)))
                : CheckResult.fail(Check.POM_SCOPES, problems);
    }

    /** The toolkit the pom declares, under the groupId of today or the one before 2026-10-05; null when neither. */
    private static Poms.Dependency toolkit(List<Poms.Dependency> declared) {
        return Poms.find(declared, CONTRACT_GROUP, TOOLKIT_ARTIFACT)
                .or(() -> Poms.find(declared, RETIRED_CONTRACT_GROUP, TOOLKIT_ARTIFACT)).orElse(null);
    }

    /** A dependency's scope as Maven reads it: an absent {@code <scope>} is {@code compile}. */
    private static String scope(Poms.Dependency dependency) {
        return dependency.scope().isEmpty() ? "compile" : dependency.scope();
    }

    // -------------------------------------------------------------------------------------------------
    // 9 — plugin deps
    // -------------------------------------------------------------------------------------------------

    /**
     * The toolkit is not {@code optional}.
     *
     * <p><b>{@code optional} means <i>not transitive</i>, and this project has shipped that mistake three
     * times.</b> On 2026-08-28 the SDK's {@code optional} toolkit meant Studio's classpath had none, so
     * {@code ServiceLoader} could not resolve {@code SdkPlugin}'s own superclass and Studio ran with an
     * empty palette and one line on stderr. On 2026-09-04 the same dependency was found {@code optional}
     * again. On 2026-09-05 it was {@code javafx-controls}, linked from {@code SdkPlugin}'s <i>constructor</i>,
     * so {@code v1.1.5} could not be instantiated by any host without JavaFX — which every headless host is.
     *
     * <p><b>It is invisible in the module that has the bug</b>, which is the whole reason it is a check
     * here. An {@code optional} dependency <i>is</i> on its own project's classpath: every test passes, the
     * jar builds, and {@code botmaker plugin validate} over a working copy passes too. Only a consumer
     * resolving the published artifact sees it — and the first consumer is a host loading the plugin.
     *
     * <p><b>Why the toolkit by name, rather than every {@code optional} dependency.</b> A plugin is nobody's
     * dependency, so {@code optional} never buys one anything — but the SDK is a library <em>and</em> a
     * plugin in one jar, and it marks the pilot's server and QR encoder {@code optional} precisely so a
     * headless bot links neither. A blanket refusal would refuse the plugin this platform was built around.
     * The toolkit is different: nothing but plugin code can name a toolkit type, so an {@code optional} one
     * is a dependency the plugin's own classes link and no consumer resolves. That is a fact about the
     * graph, not a judgement.
     */
    private static CheckResult checkPluginDeps(PluginSubject subject) {
        if (subject.pom() == null) {
            return CheckResult.skip(Check.PLUGIN_DEPS, "no pom.xml to read");
        }
        List<Poms.Dependency> declared;
        try {
            declared = Poms.dependencies(subject.pom());
        } catch (Exception e) {
            return CheckResult.fail(Check.PLUGIN_DEPS, "cannot read " + subject.pom() + ": " + e.getMessage());
        }
        Poms.Dependency toolkit = toolkit(declared);
        if (toolkit == null) {
            return CheckResult.pass(Check.PLUGIN_DEPS, "no toolkit to be optional");
        }
        if (toolkit.optional()) {
            return CheckResult.fail(Check.PLUGIN_DEPS, List.of(
                    TOOLKIT_ARTIFACT + " is declared `optional`; it must not be",
                    "`optional` means NOT TRANSITIVE: the toolkit is on this build's own classpath, so"
                            + " everything here compiles and passes, and it is absent from the classpath a"
                            + " host resolves this plugin onto",
                    "the host cannot supply one either — botmaker-studio must never depend on the toolkit —"
                            + " so the plugin fails to load and the symptom is an empty palette",
                    "remove <optional>true</optional>; a plugin is nobody's dependency, so it buys nothing"));
        }
        return CheckResult.pass(Check.PLUGIN_DEPS, "toolkit is transitive");
    }

    // -------------------------------------------------------------------------------------------------
    // 10 — plugin files
    // -------------------------------------------------------------------------------------------------

    /** Where {@code botmaker-plugin-parent} puts a plugin's {@code CHANGELOG.md} and {@code icon.png} in its jar. */
    static final String CHANGELOG_ENTRY = "META-INF/botmaker/changelog.md";
    static final String ICON_ENTRY = "META-INF/botmaker/icon.png";

    /** {@link MigrationCheck}: anything it cannot read is a skip, never a failure. */
    private static CheckResult checkMigrations(PluginSubject subject) {
        try {
            return MigrationCheck.run(subject);
        } catch (RuntimeException | LinkageError unreadable) {
            return CheckResult.skip(Check.MIGRATIONS, "could not be read: " + unreadable);
        }
    }

    /** {@link RemovalCheck}: anything it cannot read is a skip saying so, never a pass. */
    private static CheckResult checkRemovals(PluginSubject subject) {
        try {
            return RemovalCheck.run(subject);
        } catch (RuntimeException | LinkageError unreadable) {
            return CheckResult.skip(Check.REMOVALS, "could not be read: " + unreadable);
        }
    }

    /** {@link LibraryRemovalCheck}: anything it cannot read is a skip saying so, never a pass. */
    private static CheckResult checkLibraryRemovals(PluginSubject subject) {
        try {
            return LibraryRemovalCheck.run(subject);
        } catch (RuntimeException | LinkageError unreadable) {
            return CheckResult.skip(Check.LIBRARY_REMOVALS, "could not be read: " + unreadable);
        }
    }

    /**
     * The plugin's own output — the classpath's first entry, a classes directory or a jar — carries a changelog
     * and an icon. A warning at most: Studio shows a plugin without either.
     */
    private static CheckResult checkPluginFiles(PluginSubject subject) {
        Path own = subject.classpath().getFirst();
        Set<String> present = new HashSet<>();
        try {
            if (Files.isDirectory(own)) {
                for (String entry : List.of(CHANGELOG_ENTRY, ICON_ENTRY)) {
                    if (Files.isRegularFile(own.resolve(entry))) present.add(entry);
                }
            } else {
                try (ZipFile jar = new ZipFile(own.toFile())) {
                    for (String entry : List.of(CHANGELOG_ENTRY, ICON_ENTRY)) {
                        if (jar.getEntry(entry) != null) present.add(entry);
                    }
                }
            }
        } catch (IOException e) {
            return CheckResult.skip(Check.PLUGIN_FILES, "cannot read " + own + ": " + e.getMessage());
        }
        List<String> missing = new ArrayList<>();
        if (!present.contains(CHANGELOG_ENTRY)) {
            missing.add("no changelog: write CHANGELOG.md beside pom.xml (Keep a Changelog, `## [1.2.0] — date`"
                    + " sections), and Studio's upgrade dialog shows what each release changed");
        }
        if (!present.contains(ICON_ENTRY)) {
            missing.add("no icon: put a square icon.png (64 px) beside pom.xml, and Studio shows it beside the"
                    + " plugin's name instead of a puzzle piece");
        }
        if (!missing.isEmpty()) {
            missing.add("botmaker-plugin-parent copies both into the jar; a pom on another parent copies them to "
                    + CHANGELOG_ENTRY + " and " + ICON_ENTRY + " itself");
            return CheckResult.warn(Check.PLUGIN_FILES, missing);
        }
        return CheckResult.pass(Check.PLUGIN_FILES, "changelog and icon");
    }

    // -------------------------------------------------------------------------------------------------

    /** A plugin named in a report by its class, which every {@code #method} line after it belongs to. */
    static String safeId(StudioPlugin plugin) {
        return plugin.getClass().getName();
    }
}
