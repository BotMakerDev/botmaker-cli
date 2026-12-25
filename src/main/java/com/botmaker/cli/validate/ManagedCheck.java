// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.plugin.api.run.PluginPool;
import com.botmaker.plugin.api.source.ManagedClasses;
import com.botmaker.plugin.api.source.ManagedMethod;
import com.botmaker.plugin.api.source.ManagedOpenSet;
import com.botmaker.plugin.api.source.ManagedParam;
import com.botmaker.plugin.api.source.ManagedValue;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.PluginType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link Check#MANAGED}: every value a judged plugin declares in {@code managedValues()} is one a host can write — the
 * only method it ever writes being {@code public static T id() { return <expression>; }} (2026-09-27).
 *
 * <p>No host grammar runs here, so "can write" is asked the way the host would find out: the value type is
 * a class some loaded plugin declares (a type, a filled one, or the parts of one) or one the host writes itself (a JDK
 * literal, an enum), and the first value is taken apart by the declaration that writes it and put back unchanged. The
 * first value is {@code initial}, or what a declared type starts as: its {@code fresh()}, or its {@code freshCall()},
 * which is written as it is. A type declared only by its parts starts as nothing, and so does one no plugin declares,
 * so each owes an {@code initial}. An open set (the plugin's marker on a class) is written as an empty
 * class, and asks for its holder and a host-writable element type.
 */
final class ManagedCheck {

    private ManagedCheck() {
    }

    static CheckResult run(Declared declared) {
        if (!declared.unlinked().isEmpty()) return unlinked("the declared types");
        List<String> problems = new ArrayList<>();
        boolean unlinked = false;
        int sound = 0;
        for (Declared.OfPlugin plugin : declared.plugins()) {
            if (!plugin.judged()) continue;
            String id = plugin.id();
            List<ManagedValue<?>> values = plugin.values().answer();
            if (plugin.valuesUnlinked()) {
                unlinked = true;
                continue;
            }
            if (plugin.values().failed()) {
                problems.add(id + "#managedValues() threw " + plugin.values().threw());
                continue;
            }
            if (values == null) {
                problems.add(id + "#managedValues() returned null; return List.of()");
                continue;
            }
            Set<String> seen = new HashSet<>();
            for (ManagedValue<?> value : values) {
                List<String> found = valueProblems(id, value, seen, declared);
                if (found.isEmpty()) sound++;
                problems.addAll(found);
            }
            problems.addAll(mixedHolders(id, values));
            problems.addAll(poolProblems(plugin, values));
        }
        if (!problems.isEmpty()) return CheckResult.fail(Check.MANAGED, problems);
        if (unlinked) return unlinked("a plugin's managed values");
        return CheckResult.pass(Check.MANAGED, sound == 0 ? "declares no managed values"
                : sound + " managed value(s), each a method or a set of constants a host can write");
    }

    private static CheckResult unlinked(String what) {
        return CheckResult.skip(Check.MANAGED, "no JavaFX on this classpath, so " + what
                + " could not be linked to check the values against");
    }

    /**
     * A holder is one open set or the class of marked methods; parameters beside either go to their own group in
     * {@code params/}. The host writes a missing holder from its first value, so an open set beside anything else
     * of the holder's would leave the rest unwritten (2026-11-04).
     */
    private static List<String> mixedHolders(String plugin, List<ManagedValue<?>> values) {
        Map<String, List<ManagedValue<?>>> byHolder = new LinkedHashMap<>();
        for (ManagedValue<?> value : values) {
            if (value == null || value.holder() == null || value instanceof ManagedParam<?>) continue;
            byHolder.computeIfAbsent(value.holder(), holder -> new ArrayList<>()).add(value);
        }
        List<String> problems = new ArrayList<>();
        byHolder.forEach((holder, held) -> {
            if (held.size() > 1 && held.stream().anyMatch(ManagedOpenSet.class::isInstance)) {
                problems.add(plugin + ": the holder " + holder + " holds " + held.stream().map(ManagedValue::id)
                        .toList() + "; an open set is a holder of its own, so give each one its own constant");
            }
        });
        return problems;
    }

    /**
     * A pool fills a parameter its own plugin declares among its values, and one of a bot: the host deals a run a
     * value only for a parameter it bound to a method of the bot's group (2026-11-15). Or it fills a type the plugin
     * declares, so a host can write its candidates (2026-11-30); a {@code fills} step gives it no way to. The
     * candidates are this PC's data, so none is asked here. A {@code pools()} that throws is the holders check's to
     * say, and a declaration that throws the types check's.
     */
    private static List<String> poolProblems(Declared.OfPlugin declaring, List<ManagedValue<?>> values) {
        List<PluginPool<?>> pools = Asked.of(declaring.plugin()::pools).answer();
        if (pools == null) return List.of();
        Map<String, ManagedValue<?>> declared = new HashMap<>();
        for (ManagedValue<?> value : values) {
            if (value != null) declared.putIfAbsent(value.id(), value);
        }
        List<String> problems = new ArrayList<>();
        for (PluginPool<?> pool : pools) {
            if (pool.parameter().isEmpty()) {
                if (declaring.problems().isEmpty() && !declaring.declares(pool.type())) {
                    problems.add(declaring.id() + ": the pool for the type " + pool.type().getName()
                            + " fills a type its types() do not declare, so no host writes its candidates");
                }
                continue;
            }
            ManagedParam<?> parameter = pool.parameter().get();
            String at = declaring.id() + ": the pool for \"" + parameter.id() + "\"";
            ManagedValue<?> value = declared.get(parameter.id());
            if (value == null) {
                problems.add(at + " fills a parameter the plugin's values() do not declare, so no bot has it");
            } else if (!(value instanceof ManagedParam<?>) || value.type() != parameter.type()) {
                problems.add(at + " is not the parameter values() declares under that id: a "
                        + parameter.type().getName() + " parameter, declared as " + value + " of "
                        + value.type().getName() + "; build the pool from the declared constant");
            } else if (parameter.onHost()) {
                problems.add(at + " fills a value of this PC; a pool fills a parameter of the bot");
            }
        }
        return problems;
    }

    private static List<String> valueProblems(String plugin, ManagedValue<?> value, Set<String> seen,
                                              Declared declared) {
        if (value == null) return List.of(plugin + ": managedValues() holds a null");
        String id = value.id();
        String at = plugin + ": managed value \"" + id + "\"";
        List<String> problems = new ArrayList<>();
        // The id is an enum constant the contract checked when it was declared, so it has no spelling to judge.
        if (!seen.add(id)) {
            problems.add(at + " is declared twice; the bot's annotation can only mean one of them");
        }
        if (value.reason() == null || value.reason().isBlank()) {
            problems.add(at + " has no reason; it is the sentence the canvas shows when it refuses an edit there");
        }
        String why = switch (value) {
            // A set of records holds records the host declares from their components: no value of it is written.
            case ManagedOpenSet.OfRecords _ -> null;
            case ManagedOpenSet<?> set -> setProblem(set, declared.classes());
            // Opened, never created: nothing here is written by a host, so there is nothing more to prove.
            // A holder that is no simple class name was refused by the contract when the plugin declared it.
            case ManagedMethod<?> method when method.holder() == null -> null;
            case ManagedMethod<?> method -> firstProblem(method, method.form(), method.initial(), declared);
            case ManagedParam<?> param when param.holder() == null -> null;
            // A generic field — Set<Class<? extends Outcome>> — is written by the host's grammar from its leaves,
            // which no single declaration here stands for; what is left to prove is that it starts as one.
            case ManagedParam<?> param when !(param.form() instanceof Class<?>) ->
                    param.initial() == null || param.type().isInstance(param.initial()) ? null
                            : "'s first value is a " + param.initial().getClass().getName() + ", not a "
                                    + param.form().getTypeName();
            case ManagedParam<?> param -> firstProblem(param, param.form(), param.initial(), declared);
        };
        if (why != null) problems.add(at + why);
        return problems;
    }

    /** Why a host could not write a member of {@code set}, to follow the value's name, or null when it can. */
    private static String setProblem(ManagedOpenSet<?> set, List<Class<?>> known) {
        if (set instanceof ManagedClasses<?> classes) {
            // A set of classes is code the host writes; what it writes as a value is each class's setup.
            Class<?> setup = classes.setup().getReturnType();
            if (setup.isArray() || !HostWrites.writableClass(setup, known)) {
                return "'s classes return " + setup.getName() + " from " + classes.setup().getName()
                        + "(), which no loaded plugin declares, so no host can write a class's setup";
            }
            // Each field's initialiser is written as a value of the field type.
            Class<?> field = classes.fieldType();
            return field.isArray() || !HostWrites.writableClass(field, known)
                    ? "'s classes hold fields of " + field.getName() + ", which no loaded plugin"
                            + " declares, so no host can write one" : null;
        }
        // Each constant's initialiser is written as a value of the element type, so a host must write one.
        Class<?> element = set.type();
        return element.isArray() || !HostWrites.writableClass(element, known)
                ? " holds constants of " + element.getName() + ", which no loaded plugin"
                        + " declares, so no host can write one" : null;
    }

    /**
     * Why a host could not write the method returning {@code initial}, or what a {@code form} starts as when that is
     * null; to follow the value's name, or null when it can.
     */
    private static String firstProblem(ManagedValue<?> value, Type form, Object initial, Declared declared) {
        Class<?> raw = value.type();
        String name = raw.getName();
        PluginType<?> type = declared.type(raw);
        List<ComponentType<?>> shapes = declared.shapes(raw);
        if (type == null && shapes.isEmpty() && !HostWrites.unaided(raw)) {
            return " returns " + name + ", which no loaded plugin declares, so no host can"
                    + " write the `public static " + raw.getSimpleName() + "` method holding it";
        }
        Object first = initial;
        if (first == null) {
            // With its arguments a container starts empty, whatever it holds; an entry is never empty, and no other
            // generic type starts as anything.
            boolean generic = !(form instanceof Class<?>);
            if (generic && HostWrites.container(raw) && raw != Map.Entry.class) return null;
            if (generic) return " has no initial value, and a host starts no " + form.getTypeName()
                    + "; give the ManagedValue an initial";
            if (type == null) {
                return " has no initial value, and no loaded plugin declares what a " + name
                        + " starts as; give the ManagedValue an initial";
            }
            Asked<Object> fresh = Asked.of(type::fresh);
            if (fresh.failed()) return ": " + name + " fresh() threw " + fresh.threw();
            first = fresh.answer();
            if (first == null) return callProblem(type, name);
        }
        if (!HostWrites.boxed(raw).isInstance(first)) {
            return "'s first value is a " + first.getClass().getName() + ", not a " + name;
        }
        // A record is written as its constructor, declared or not, and a value of a declared subclass by that one.
        if (declared.filledOnly(raw) && !HostWrites.unaided(raw) && !(first instanceof Record)
                && declared.shapes(first.getClass()).isEmpty()) {
            return "'s initial cannot be written: " + name + " is declared by a fills step, whose only Java is the"
                    + " step's call; leave the initial null to start as that call";
        }
        if (shapes.isEmpty()) return null;
        Object written = first;
        Asked<String> why = Asked.of(() -> rewriteProblem(declared, raw, written));
        return why.failed() ? ": taking its first value apart and back threw " + why.threw() : why.answer();
    }

    /** Why a type that has no fresh value does not start as a call either, or null when it does. */
    private static String callProblem(PluginType<?> type, String name) {
        Asked<Method> call = Asked.of(type::freshCall);
        if (call.failed()) return ": " + name + " freshCall() threw " + call.threw();
        if (call.answer() == null) {
            return " has no initial value, and " + name + " has no fresh() to start"
                    + " from; give the ManagedValue an initial";
        }
        String why = TypesCheck.freshCallProblem(call.answer(), name);
        return why == null ? null
                : " has no initial value, and " + name + " freshCall() " + call.answer() + " " + why;
    }

    /** Why the Java a host writes for {@code first} would not return it, or null when it would. */
    private static String rewriteProblem(Declared declared, Class<?> cls, Object first) {
        ComponentType<?> shape = declared.writer(cls, first);
        if (shape == null) {
            return "'s first value is one none of its declarations writes (when), so no host can write it";
        }
        // A first value equal to one of the shape's constants is written by name (Plan.NONE), never rebuilt.
        if (isConstant(shape, first)) return null;
        List<Object> parts = shape.componentsOf(first);
        Object back = shape.build(parts);
        // By parts as well as by equals, as the types check compares: most classes a plugin writes
        // have no equals, and such a value is still one the host writes back unchanged.
        if (first.equals(back) || back != null && parts.equals(shape.componentsOf(back))) return null;
        return ": " + shape.type().getSimpleName() + " builds " + back + " from the parts of "
                + first + ", so the method a host writes would not return the value declared";
    }

    /** Whether {@code value} equals one of {@code shape}'s constants, which the host writes by its name. */
    private static boolean isConstant(ComponentType<?> shape, Object value) {
        List<Field> constants = shape.constants();
        if (constants == null) return false;
        for (Field field : constants) {
            try {
                if (Modifier.isStatic(field.getModifiers()) && value.equals(field.get(null))) return true;
            } catch (IllegalAccessException e) {
                // not public: the host ignores it, so the value is rebuilt
            }
        }
        return false;
    }
}
