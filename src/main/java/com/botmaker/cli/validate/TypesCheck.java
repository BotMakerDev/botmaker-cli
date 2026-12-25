// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.PluginType;
import com.botmaker.plugin.host.FilledTypes;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link Check#TYPES}: what a plugin says about its values holds. {@code types()} and {@code componentTypes()} answer,
 * every {@code PluginType} names a class and a fresh value of it, no class is declared twice in this build,
 * and a {@code ComponentType} takes its fresh value apart and puts it back.
 *
 * <p><b>The clash rule is the host's and no stricter.</b> {@code PluginHost.compose} leaves out a plugin
 * whose {@code types()} names a class another plugin already declared, and says so in Manage Plugins;
 * this is the same rule asked before anyone installs the pair. It replaced a registry-wide check on
 * string ids, which existed because an id was chosen by its author and written into project files. A
 * class is named by its package, which is its author's, so two plugins meet over one only when they
 * are loaded together — and a plugin brought by the one submitted is loaded here, beside it.
 *
 * <p><b>The round trip compares parts, never values.</b> {@code components(build(components(fresh())))}
 * must equal {@code components(fresh())}. Most classes a plugin writes have no {@code equals}, so asking
 * for equal values would refuse sound types; the parts are what the host writes, so parts that survive
 * the trip are the property the host relies on. A component type with no declared type of the same
 * class — the SDK's flow parts, which are never picked — has no fresh value to take apart and is only
 * checked for answering its component list.
 *
 * <p>Soundness is asked only of the plugin being judged: a plugin the classpath carries because the
 * submitted one depends on it answers for its own types under its own entry. The clash is asked of
 * everyone, because it is a fact about the two together.
 */
final class TypesCheck {

    private TypesCheck() {
    }

    static CheckResult run(Declared declared) {
        List<String> problems = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<String> unlinked = declared.unlinked();
        Map<String, String> owners = new HashMap<>();
        // Null when some plugin's declarations are unknown here: a part it would have answered for must not fail as
        // declared by nobody, so the walk over the parts is not run.
        List<String> valuesUnlinked = declared.valuesUnlinked();
        List<Class<?>> known = unlinked.isEmpty() && valuesUnlinked.isEmpty() ? declared.partClasses() : null;
        List<Class<?>> literals = declared.literals();
        int roundTrips = 0;
        for (Declared.OfPlugin plugin : declared.plugins()) {
            String id = plugin.id();
            problems.addAll(plugin.problems());
            if (plugin.unlinked()) continue;

            Map<String, Object> fresh = new HashMap<>();
            for (Declared.Type type : plugin.types()) {
                String name = type.cls().getName();
                names.add(type.cls().getSimpleName());
                String owner = owners.putIfAbsent(name, id);
                if (owner != null) {
                    problems.add(owner.equals(id)
                            ? id + " declares " + name + " twice; list each type once in types()"
                            : id + " declares " + name + ", which " + owner + " already declares. A host loads"
                                    + " the first and leaves the other plugin out");
                }
                if (!plugin.judged()) continue;
                Asked<Object> value = Asked.of(type.declaration()::fresh);
                if (value.failed()) {
                    problems.add(id + ": " + name + " fresh() threw " + value.threw());
                } else if (value.answer() == null) {
                    String why = startProblem(type.declaration(), name);
                    if (why != null) problems.add(id + ": " + name + " " + why);
                } else if (!HostWrites.boxed(type.cls()).isInstance(value.answer())) {
                    problems.add(id + ": " + name + " fresh() returned a " + value.answer().getClass().getName()
                            + ", which is not a " + name);
                } else {
                    fresh.put(name, value.answer());
                }
            }
            // A fills step declares its return type as the host does: after the plugin's own, which win.
            for (FilledTypes.Filled each : plugin.filled().filled()) {
                String name = each.type().getName();
                String owner = owners.putIfAbsent(name, id);
                if (owner == null) {
                    names.add(each.type().getSimpleName());
                } else if (!owner.equals(id)) {
                    problems.add(id + " fills " + name + " (fills " + each.call().getName() + "()), which " + owner
                            + " already declares. A host loads the first and leaves the other plugin out");
                }
            }

            if (!plugin.judged()) continue;
            for (String problem : plugin.filled().problems()) problems.add(id + ": " + problem);
            for (ComponentType<?> shape : plugin.shapes()) {
                // A class written by several factories: the fresh value is tried on the one a host writes it with.
                String typeName = typeName(shape);
                Object value = typeName == null ? null : fresh.get(typeName);
                ComponentType<?> writer = value == null ? null : Asked.<ComponentType<?>>of(
                        () -> ComponentType.writer(ways(plugin, typeName), value)).answer();
                List<String> found = shapeProblems(id, shape, writer, fresh, known, literals);
                if (found == null) {
                    roundTrips++;
                } else {
                    problems.addAll(found);
                }
            }
            // A class written by several factories: one of them, at least, writes the fresh value.
            for (Map.Entry<String, Object> each : fresh.entrySet()) {
                List<ComponentType<?>> own = ways(plugin, each.getKey());
                if (!own.isEmpty() && own.stream().noneMatch(shape -> writesQuietly(shape, each.getValue()))) {
                    problems.add(id + ": " + each.getKey() + " fresh() is a value none of its declarations writes"
                            + " (when), so a host cannot write a new one");
                }
            }
        }
        if (!problems.isEmpty()) {
            return CheckResult.fail(Check.TYPES, problems);
        }
        if (!unlinked.isEmpty()) {
            return CheckResult.skip(Check.TYPES, "no JavaFX on this classpath, and the declared types of "
                    + String.join(", ", unlinked) + " could not be linked without it. Put javafx-controls on"
                    + " the classpath to check them here");
        }
        if (!valuesUnlinked.isEmpty()) {
            return CheckResult.skip(Check.TYPES, "no JavaFX on this classpath, and the managed values of "
                    + String.join(", ", valuesUnlinked) + " could not be linked without it, so the parts of the"
                    + " declared types were not checked. Put javafx-controls on the classpath to check them here");
        }
        String summary = names.isEmpty() ? "none declared"
                : String.join(", ", names) + (roundTrips == 0 ? "" : "; " + roundTrips + " round-tripped");
        return CheckResult.pass(Check.TYPES, summary);
    }

    /** Every way {@code plugin} writes the class {@code name}. */
    private static List<ComponentType<?>> ways(Declared.OfPlugin plugin, String name) {
        return plugin.shapes().stream().filter(shape -> name.equals(typeName(shape))).toList();
    }

    /**
     * Why a type with no fresh value starts as nothing, or null when it starts as a call. The contract's one
     * exception: a type whose fresh form is a call the bot evaluates answers {@code freshCall()} instead. Declared
     * through steps it is a palette's fills step, checked apart; this is a {@link PluginType} implemented by hand.
     */
    private static String startProblem(PluginType<?> type, String name) {
        Asked<Method> call = Asked.of(type::freshCall);
        if (call.failed()) return "freshCall() threw " + call.threw();
        if (call.answer() == null) {
            return "answers neither fresh() nor freshCall(); a new value has to start as something, and the host"
                    + " writes it into the bot's source";
        }
        String why = freshCallProblem(call.answer(), name);
        return why == null ? null : "freshCall() " + call.answer() + " " + why;
    }

    /**
     * Why the host could not write {@code call} as a fresh {@code typeName}, or {@code null} when it can: the
     * contract's shape is a public static method with no parameters returning the type by name. A host skips
     * one of any other shape, which leaves the type declarable with nothing to start as.
     */
    static String freshCallProblem(Method call, String typeName) {
        if (!Modifier.isPublic(call.getModifiers()) || !Modifier.isStatic(call.getModifiers())) {
            return "is not public static; the host writes Owner." + call.getName() + "() with no instance";
        }
        if (call.getParameterCount() != 0) {
            return "takes parameters; the host writes the call with no arguments";
        }
        if (!call.getReturnType().getName().equals(typeName)) {
            return "returns " + call.getReturnType().getName() + ", not " + typeName;
        }
        return null;
    }

    /**
     * Why the host could not write or read a value through {@code factory}, or {@code null} when it can.
     *
     * <p>A constructor must be {@code type}'s own. A method must return {@code type} or a supertype of it —
     * {@code Source.current()} returns the interface its value implements. An instance method is a chain on
     * part 0, so part 0 must be of the class that declares it, and the parameters are the parts after it. A
     * varargs parameter stands for the last declared part repeated.
     */
    static String factoryProblem(Executable factory, Class<?> type, List<Class<?>> parts) {
        if (!Modifier.isPublic(factory.getModifiers())) return "is not public; a bot calls it";
        List<Class<?>> arguments = parts;
        if (factory instanceof Method method && !Modifier.isStatic(method.getModifiers())) {
            if (parts.isEmpty() || !method.getDeclaringClass().isAssignableFrom(parts.getFirst())) {
                return "is an instance method of " + method.getDeclaringClass().getName()
                        + ", so part 0 is its receiver, and part 0 is "
                        + (parts.isEmpty() ? "missing" : "a " + parts.getFirst().getName());
            }
            arguments = parts.subList(1, parts.size());
        }
        List<Class<?>> declared = List.of(factory.getParameterTypes());
        if (!fits(declared, arguments, factory.isVarArgs())) {
            return "takes " + names(declared) + ", where componentTypes() declares " + names(arguments);
        }
        if (factory instanceof Constructor<?> constructor) {
            return constructor.getDeclaringClass() == type ? null
                    : "constructs a " + constructor.getDeclaringClass().getName() + ", not a " + type.getName();
        }
        Class<?> returned = ((Method) factory).getReturnType();
        return returned.isAssignableFrom(type) ? null
                : "returns " + returned.getName() + ", which a " + type.getName() + " is not";
    }

    private static boolean fits(List<Class<?>> declared, List<Class<?>> parts, boolean varargs) {
        if (declared.size() != parts.size()) return false;
        for (int i = 0; i < declared.size(); i++) {
            Class<?> want = declared.get(i);
            if (varargs && i == declared.size() - 1) want = want.getComponentType();
            if (want != parts.get(i)) return false;
        }
        return true;
    }

    private static String names(List<Class<?>> types) {
        return types.stream().map(Class::getName).toList().toString();
    }

    /** {@code shape}'s class name; null when it throws, which {@link #shapeProblems} reports. */
    private static String typeName(ComponentType<?> shape) {
        Class<?> cls = Declared.classOf(shape);
        return cls == null ? null : cls.getName();
    }

    /** Whether {@code shape} writes {@code value}; false when it throws, which {@link #shapeProblems} reports. */
    private static boolean writesQuietly(ComponentType<?> shape, Object value) {
        try {
            return shape.writesAny(value);
        } catch (RuntimeException | LinkageError | AssertionError e) {
            return false;
        }
    }

    /**
     * What is wrong with one component type, or {@code null} when it took a fresh value apart and put it back.
     * An empty list means it answered and there was no value to try it on. The fresh value is tried only when
     * {@code writer} — the declaration of its class a host writes it with,
     * {@link ComponentType#writer} — is this one.
     */
    private static List<String> shapeProblems(String id, ComponentType<?> shape, ComponentType<?> writer,
                                              Map<String, Object> fresh, List<Class<?>> known,
                                              List<Class<?>> literals) {
        List<String> problems = new ArrayList<>();
        Class<?> cls;
        List<Class<?>> kinds;
        try {
            cls = shape.type();
            kinds = shape.componentTypes();
        } catch (RuntimeException | LinkageError | AssertionError e) {
            problems.add(id + ": a component type threw answering type() or componentTypes(): " + e);
            return problems;
        }
        if (cls == null || kinds == null) {
            problems.add(id + ": a component type answered null from "
                    + (cls == null ? "type()" : cls.getName() + ".componentTypes()"));
            return problems;
        }
        String name = cls.getName();
        Executable factory;
        try {
            factory = shape.factory();
        } catch (RuntimeException | LinkageError | AssertionError e) {
            problems.add(id + ": " + name + " factory() threw " + e);
            return problems;
        }
        if (factory == null) {
            problems.add(id + ": " + name + " factory() returned null; the host has nothing to write it with");
            return problems;
        }
        String why = factoryProblem(factory, cls, kinds);
        if (why != null) {
            problems.add(id + ": " + name + " factory() " + factory + " " + why);
            return problems;
        }
        List<String> unwritables = new ArrayList<>();
        if (known != null) unwritables.addAll(HostWrites.unwritableParts(factory, known, literals));
        for (String unwritable : unwritables) {
            problems.add(id + ": " + name + " " + unwritable + ", so a host cannot write a " + cls.getSimpleName()
                    + " holding one: declare it, or write the part as a type a host writes");
        }
        if (!problems.isEmpty()) {
            return problems;
        }
        Object value = fresh.get(name);
        if (value == null) {
            return problems;
        }
        // A class written by several factories: the fresh value may be another declaration's to write (writer).
        try {
            if (!shape.writesAny(value)) return problems;
        } catch (RuntimeException | LinkageError | AssertionError e) {
            problems.add(id + ": " + name + " writes(fresh()) threw " + e);
            return problems;
        }
        if (writer != null && writer != shape) return problems;
        try {
            List<Object> parts = shape.componentsOf(value);
            if (parts == null) {
                problems.add(id + ": " + name + " components(fresh()) returned null");
                return problems;
            }
            String partsWhy = partsProblem(factory, kinds, parts);
            if (partsWhy != null) {
                problems.add(id + ": " + name + " " + partsWhy);
                return problems;
            }
            Object rebuilt = shape.build(parts);
            if (rebuilt == null) {
                problems.add(id + ": " + name + " build(components(fresh())) returned null");
                return problems;
            }
            List<Object> again = shape.componentsOf(rebuilt);
            if (!parts.equals(again)) {
                problems.add(id + ": " + name + " does not survive build(components(…)): " + parts
                        + " came back as " + again + ". The host writes the parts and reads them back"
                        + " through build(), so a value that changes on the way is rewritten on every save");
            }
        } catch (RuntimeException | LinkageError | AssertionError e) {
            problems.add(id + ": " + name + " threw taking its fresh value apart or putting it back: " + e);
        }
        return problems.isEmpty() ? null : problems;
    }

    /**
     * Why {@code parts}, a fresh value taken apart, is not what {@code kinds} declares, or {@code null} when it
     * is: one part per declared kind, each an instance of it — except that a varargs factory's last kind
     * repeats, any number of times (none included), as the host's grammar reads the call.
     */
    static String partsProblem(Executable factory, List<Class<?>> kinds, List<Object> parts) {
        boolean varargs = factory.isVarArgs() && !kinds.isEmpty();
        boolean counts = varargs ? parts.size() >= kinds.size() - 1 : parts.size() == kinds.size();
        if (!counts) {
            return "components(fresh()) answered " + parts.size() + " part(s), where componentTypes() declares "
                    + (varargs ? "at least " + (kinds.size() - 1) : kinds.size());
        }
        for (int i = 0; i < parts.size(); i++) {
            Object part = parts.get(i);
            Class<?> kind = kinds.get(Math.min(i, kinds.size() - 1));
            if (part != null && !HostWrites.boxed(kind).isInstance(part)) {
                return "part " + i + " is a " + part.getClass().getName()
                        + ", where componentTypes() declares " + kind.getName();
            }
        }
        return null;
    }
}
