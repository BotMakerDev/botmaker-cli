// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import java.lang.invoke.MethodType;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** What a host can write as Java, by itself or through what the loaded plugins declare: the rule of every check. */
final class HostWrites {

    /**
     * The containers a host writes by itself — {@code List.of(…)}, {@code Map.ofEntries(…)} and the rest — as
     * Studio's grammar does (its {@code ValueContainer.ALL}); their type arguments are what must be writable.
     */
    private static final List<Class<?>> CONTAINERS = List.of(List.class, Map.class, Set.class,
            Deque.class, Map.Entry.class, Optional.class);

    private HostWrites() {
    }

    /** Whether {@code cls} is a container a host writes by itself. */
    static boolean container(Class<?> cls) {
        return CONTAINERS.contains(cls);
    }

    /**
     * Whether a host writes a value of {@code cls} with no declaration of it: a JDK literal, an enum's constant or a
     * container. It can write one it is given; it cannot start one, which takes a declaration.
     */
    static boolean unaided(Class<?> cls) {
        Class<?> boxed = boxed(cls);
        return cls.isEnum() || cls == String.class || boxed == Boolean.class || boxed == Character.class
                || Number.class.isAssignableFrom(boxed) && boxed.getName().startsWith("java.lang.")
                || container(cls);
    }

    /**
     * One sentence per part of {@code factory} a host could not write, naming the path to it — {@code part 1
     * (java.util.List<p.Step>) holds p.Step, which no loaded plugin declares}. Empty when every part is
     * writable (2026-10-05).
     *
     * <p>The fresh-value round trip of {@link TypesCheck} proves only the value a type starts as, and a fresh value's lists
     * are usually empty: a {@code Flow} with no activities round-trips while its {@code Activity} is declared by
     * nobody, and the first one the user draws is a value the host cannot write. So this walks the factory's
     * <em>declared</em> parameter types instead — a receiver, each parameter, a varargs element — through the
     * host's containers to every leaf, and asks of each leaf what the host's grammar asks: a JDK literal, an
     * enum, {@code Object}, or a class some loaded plugin declares (or one such class's supertype, written
     * through the declaration of the value's own class).
     */
    static List<String> unwritableParts(Executable factory, List<Class<?>> known, List<Class<?>> literals) {
        List<Type> parts = new ArrayList<>();
        if (factory instanceof Method method && !Modifier.isStatic(method.getModifiers())) {
            parts.add(method.getDeclaringClass());
        }
        Type[] parameters = factory.getGenericParameterTypes();
        if (parameters.length != factory.getParameterCount()) {
            // An inner class's constructor answers its generic types without the outer instance; read the raw ones.
            parameters = factory.getParameterTypes();
        }
        for (int i = 0; i < parameters.length; i++) {
            Type part = parameters[i];
            if (factory.isVarArgs() && i == parameters.length - 1) part = elementOf(part);
            parts.add(part);
        }
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            String leaf = unwritable(parts.get(i), known, literals, new HashSet<>());
            if (leaf != null) {
                problems.add("part " + i + " (" + parts.get(i).getTypeName() + ") " + leaf);
            }
        }
        return problems;
    }

    /**
     * Why a host could not write a value of {@code type}, or {@code null} when it can. A {@code Class<X>} is
     * written as a class literal of a bot's nested enum ({@code Activities.Collect.class}) when some loaded plugin
     * declares a grouped open set whose element is an {@code X} — {@code literals}, from {@link Declared#literals}.
     */
    private static String unwritable(Type type, List<Class<?>> known, List<Class<?>> literals,
                                     Set<Type> seen) {
        if (!seen.add(type)) return null;
        return switch (type) {
            case Class<?> cls when cls.isArray() -> "is an array, which no host writes outside a varargs tail";
            case Class<?> cls -> writableClass(cls, known) ? null
                    : "holds " + cls.getName() + ", which no loaded plugin declares";
            case ParameterizedType generic when generic.getRawType() == Class.class -> {
                Class<?> bound = erasure(generic.getActualTypeArguments()[0]);
                yield literals.stream().anyMatch(bound::isAssignableFrom) ? null
                        : "holds java.lang.Class, which no loaded plugin's grouped open set writes as a class"
                          + " literal of " + bound.getName();
            }
            case ParameterizedType generic -> {
                Class<?> raw = (Class<?>) generic.getRawType();
                boolean container = container(raw);
                if (!container && !writableClass(raw, known)) {
                    yield "holds " + raw.getName() + ", which no loaded plugin declares";
                }
                // A method reference writes a functional interface whole: its type arguments are never values.
                if (!container && functional(raw) && known.stream().noneMatch(raw::isAssignableFrom)) yield null;
                for (Type argument : generic.getActualTypeArguments()) {
                    String why = unwritable(argument, known, literals, seen);
                    if (why != null) yield why;
                }
                yield null;
            }
            case WildcardType wildcard -> unwritable(wildcard.getUpperBounds()[0], known, literals, seen);
            case TypeVariable<?> variable -> unwritable(variable.getBounds()[0], known, literals, seen);
            case GenericArrayType ignored ->
                    "is an array, which no host writes outside a varargs tail";
            default -> "is a " + type.getTypeName() + ", which no host writes";
        };
    }

    /** The class {@code type} stands for: itself, its raw type, or its upper bound, {@code Object} for anything else. */
    private static Class<?> erasure(Type type) {
        return switch (type) {
            case Class<?> cls -> cls;
            case ParameterizedType generic -> erasure(generic.getRawType());
            case WildcardType wildcard -> erasure(wildcard.getUpperBounds()[0]);
            case TypeVariable<?> variable -> erasure(variable.getBounds()[0]);
            default -> Object.class;
        };
    }

    /** Whether a host writes a value of {@code cls}, given {@code known}, the classes the loaded plugins declare. */
    static boolean writableClass(Class<?> cls, List<Class<?>> known) {
        if (cls == Object.class || unaided(cls)) return true;
        for (Class<?> declared : known) if (cls.isAssignableFrom(declared)) return true;
        return functional(cls);
    }

    /**
     * Whether {@code cls} is a functional interface, whose only Java is a method reference — a
     * {@code Chore}, written {@code Crops::water}. The host writes such a part through its source-leaf
     * path, from the text the declaration's {@code components} hands over (`two-strings.md`), so no plugin
     * declares it and none need to.
     */
    private static boolean functional(Class<?> cls) {
        if (!cls.isInterface() || cls.isAnnotation()) return false;
        int abstracts = 0;
        for (Method method : cls.getMethods()) {
            if (!Modifier.isAbstract(method.getModifiers()) || objectMethod(method)) continue;
            abstracts++;
        }
        return abstracts == 1;
    }

    /** Whether {@code method} restates one of {@code Object}'s public methods, which no lambda implements. */
    private static boolean objectMethod(Method method) {
        try {
            Object.class.getMethod(method.getName(), method.getParameterTypes());
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** A varargs parameter's element type. */
    private static Type elementOf(Type array) {
        if (array instanceof Class<?> cls && cls.isArray()) return cls.getComponentType();
        if (array instanceof GenericArrayType generic) return generic.getGenericComponentType();
        return array;
    }

    /** {@code int.class} as {@code Integer.class}: a value handed around as an {@code Object} is boxed. */
    static Class<?> boxed(Class<?> type) {
        return MethodType.methodType(type).wrap().returnType();
    }
}
