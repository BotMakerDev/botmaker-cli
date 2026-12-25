// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.plugin.api.StudioPlugin;
import com.botmaker.plugin.api.source.ManagedClasses;
import com.botmaker.plugin.api.source.ManagedOpenSet;
import com.botmaker.plugin.api.source.ManagedValue;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.PluginType;
import com.botmaker.plugin.host.FilledTypes;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What the loaded plugins declare about values, read once, in the order a host reads it: the types with those a
 * palette's {@code fills} step declares, every way each class is written, and which plugins could not be linked
 * here. {@link TypesCheck} and {@link ManagedCheck} both judge by it.
 */
final class Declared {

    /** A declared type that answered its class. */
    record Type(Class<?> cls, PluginType<?> declaration) {
    }

    /**
     * One plugin's declarations.
     *
     * @param id       what a report calls it
     * @param judged   whether this run answers for it, or it is only here as another's dependency
     * @param unlinked whether its types or its component types link JavaFX and this classpath has none: what it
     *                 declares is then unknown
     * @param valuesUnlinked the same of its managed values
     * @param types    its {@code types()}, less what {@code problems} names
     * @param shapes   every way it writes a value, as {@link Declared#shapes(Class)} orders them; one that throws
     *                 answering its class is among them
     * @param problems what is wrong with the two lists themselves
     */
    record OfPlugin(StudioPlugin plugin, String id, boolean judged, boolean unlinked, boolean valuesUnlinked,
                    List<Type> types, List<ComponentType<?>> shapes, FilledTypes.Found filled,
                    Asked<List<ManagedValue<?>>> values, List<String> problems) {

        /** Whether it declares {@code cls} itself, a {@code fills} step aside: a host has a call to write one with. */
        boolean declares(Class<?> cls) {
            return types.stream().anyMatch(type -> type.cls() == cls)
                    || shapes.stream().anyMatch(shape -> classOf(shape) == cls);
        }
    }

    /** The type a host declares for a {@code fills} step: it starts as the step's call and is written no other way. */
    private record Filling<T>(Class<T> type, Method freshCall) implements PluginType<T> {
        @Override
        public T fresh() {
            return null;
        }
    }

    private final List<OfPlugin> plugins;
    private final Map<String, PluginType<?>> types = new HashMap<>();
    private final Map<String, List<ComponentType<?>>> shapes = new HashMap<>();
    private final Set<Class<?>> classes = new LinkedHashSet<>();

    private Declared(List<OfPlugin> plugins) {
        this.plugins = List.copyOf(plugins);
        for (OfPlugin plugin : plugins) {
            for (Type type : plugin.types()) {
                types.putIfAbsent(type.cls().getName(), type.declaration());
                classes.add(type.cls());
            }
            for (FilledTypes.Filled filled : plugin.filled().filled()) {
                types.putIfAbsent(filled.type().getName(), new Filling<>(filled.type(), filled.call()));
                classes.add(filled.type());
            }
            for (ComponentType<?> shape : plugin.shapes()) {
                Class<?> cls = classOf(shape);
                if (cls == null) continue;
                shapes.computeIfAbsent(cls.getName(), name -> new ArrayList<>()).add(shape);
                classes.add(cls);
            }
        }
        shapes.replaceAll((name, all) -> chainsLast(all));
    }

    /** Asks every plugin of {@code plugins}. {@code javafx} is whether this classpath has it. */
    static Declared read(List<StudioPlugin> plugins, Set<StudioPlugin> judged, boolean javafx) {
        return new Declared(plugins.stream().map(plugin -> read(plugin, judged.contains(plugin), javafx)).toList());
    }

    private static OfPlugin read(StudioPlugin plugin, boolean judged, boolean javafx) {
        String id = PluginValidator.safeId(plugin);
        List<String> problems = new ArrayList<>();
        Asked<List<PluginType<?>>> askedTypes = Asked.of(plugin::types);
        Asked<List<ComponentType<?>>> askedShapes = Asked.of(plugin::componentTypes);
        boolean unlinked = askedTypes.lacksJavaFx(javafx) || askedShapes.lacksJavaFx(javafx);

        List<Type> types = new ArrayList<>();
        List<PluginType<?>> listed = answered(askedTypes, id + "#types()", javafx, problems);
        for (int i = 0; i < listed.size(); i++) {
            PluginType<?> type = listed.get(i);
            String at = id + ": types()[" + i + "]";
            if (type == null) {
                problems.add(at + " is null");
                continue;
            }
            Asked<Class<?>> cls = Asked.of(type::type);
            if (cls.failed()) {
                problems.add(at + ".type() threw " + cls.threw());
            } else if (cls.answer() == null) {
                problems.add(at + ".type() returned null");
            } else {
                types.add(new Type(cls.answer(), type));
            }
        }

        List<ComponentType<?>> shapes = new ArrayList<>();
        for (Type type : types) if (type.declaration() instanceof ComponentType<?> shape) shapes.add(shape);
        for (ComponentType<?> shape : answered(askedShapes, id + "#componentTypes()", javafx, problems)) {
            if (shape == null) {
                problems.add(id + ": componentTypes() holds a null");
            } else if (shapes.stream().noneMatch(listedToo -> listedToo == shape)) {
                shapes.add(shape);
            }
        }

        // A palette that throws is the palette check's to say.
        FilledTypes.Found filled = Asked.of(() -> FilledTypes.of(plugin)).answer();
        Asked<List<ManagedValue<?>>> values = Asked.of(plugin::managedValues);
        return new OfPlugin(plugin, id, judged, unlinked, values.lacksJavaFx(javafx), List.copyOf(types),
                chainsLast(shapes), filled == null ? new FilledTypes.Found(List.of(), List.of()) : filled,
                values, List.copyOf(problems));
    }

    /** The list {@code asked} answered; empty, with the reason among {@code problems}, when there is none. */
    private static <T> List<T> answered(Asked<List<T>> asked, String question, boolean javafx, List<String> problems) {
        if (asked.answer() != null) return asked.answer();
        if (!asked.failed()) {
            problems.add(question + " returned null; return List.of()");
        } else if (!asked.lacksJavaFx(javafx)) {
            problems.add(question + " threw " + asked.threw());
        }
        return List.of();
    }

    /**
     * {@code shapes} with each chain on part 0 after the others, as a host picks: a chain writes a value only when no
     * factory or static method of its class builds it back.
     */
    private static List<ComponentType<?>> chainsLast(List<ComponentType<?>> shapes) {
        List<ComponentType<?>> ordered = new ArrayList<>(shapes.stream().filter(shape -> !chain(shape)).toList());
        shapes.stream().filter(Declared::chain).forEach(ordered::add);
        return List.copyOf(ordered);
    }

    private static boolean chain(ComponentType<?> shape) {
        Class<?> cls = classOf(shape);
        Executable factory = Asked.<Executable>of(shape::factory).answer();
        return cls != null && factory instanceof Method method && !Modifier.isStatic(method.getModifiers())
                && method.getDeclaringClass().isAssignableFrom(cls);
    }

    /** {@code shape}'s class; null when it answers none or throws, which {@link TypesCheck} reports. */
    static Class<?> classOf(ComponentType<?> shape) {
        return Asked.<Class<?>>of(shape::type).answer();
    }

    /** Every loaded plugin's declarations, in loading order. */
    List<OfPlugin> plugins() {
        return plugins;
    }

    /** The plugins whose declarations are unknown here, since they link JavaFX. */
    List<String> unlinked() {
        return plugins.stream().filter(OfPlugin::unlinked).map(OfPlugin::id).toList();
    }

    /** The declaration a host has of {@code cls}, a filled one included; null when no plugin declares it as a type. */
    PluginType<?> type(Class<?> cls) {
        return types.get(cls.getName());
    }

    /** Whether {@code cls} is a type by a {@code fills} step alone, whose only Java is the step's call. */
    boolean filledOnly(Class<?> cls) {
        return type(cls) instanceof Filling<?> && shapes(cls).isEmpty();
    }

    /** Every way a host writes a {@code cls}, for {@link ComponentType#writer} to pick from. */
    List<ComponentType<?>> shapes(Class<?> cls) {
        return shapes.getOrDefault(cls.getName(), List.of());
    }

    /**
     * The way a host writes {@code value} as a {@code cls}, or null when it has none: a chain on part 0 only keeps
     * what another declaration would lose, so one of the others has to take the value first.
     */
    ComponentType<?> writer(Class<?> cls, Object value) {
        List<ComponentType<?>> all = shapes(cls);
        List<ComponentType<?>> unchained = all.stream().filter(shape -> !chain(shape)).toList();
        return ComponentType.writer(unchained, value) == null ? null : ComponentType.writer(all, value);
    }

    /** The plugins whose managed values are unknown here, since they link JavaFX. */
    List<String> valuesUnlinked() {
        return plugins.stream().filter(OfPlugin::valuesUnlinked).map(OfPlugin::id).toList();
    }

    /** Every class some plugin declares, judged or not, as a type or as the parts of one. */
    List<Class<?>> classes() {
        return List.copyOf(classes);
    }

    /**
     * What a host writes a part through: {@link #classes()}, a set of classes' field, written as a reference to it
     * ({@code Screens.MARKET.beerBuy}), and its element, when referred to by name, as its constant
     * ({@code Screens.MARKET}).
     */
    List<Class<?>> partClasses() {
        Set<Class<?>> known = new LinkedHashSet<>(classes);
        for (ManagedValue<?> value : managedValues()) {
            if (!(value instanceof ManagedClasses<?> set)) continue;
            known.add(set.fieldType());
            if (set.isReferredByName()) known.add(set.type());
        }
        known.removeIf(Objects::isNull);
        return List.copyOf(known);
    }

    /**
     * The element of each grouped open set ({@code ofEnumGroups(…).groupedAs(…)}) some loaded plugin declares — the
     * types a {@code Class<…>} part may be written for, as a class literal of one of the bot's nested enums.
     */
    List<Class<?>> literals() {
        List<Class<?>> literals = new ArrayList<>();
        for (ManagedValue<?> value : managedValues()) {
            if (value instanceof ManagedOpenSet.EnumGroups<?>) literals.add(value.type());
        }
        return List.copyOf(literals);
    }

    /** Every plugin's managed values; one whose values throw adds nothing, and {@link ManagedCheck} reports it. */
    private List<ManagedValue<?>> managedValues() {
        List<ManagedValue<?>> all = new ArrayList<>();
        for (OfPlugin plugin : plugins) if (plugin.values().answer() != null) all.addAll(plugin.values().answer());
        return all;
    }
}
