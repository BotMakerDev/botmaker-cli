// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import io.github.classgraph.ArrayTypeSignature;
import io.github.classgraph.BaseTypeSignature;
import io.github.classgraph.ClassGraph;
import io.github.classgraph.ClassInfo;
import io.github.classgraph.ClassRefTypeSignature;
import io.github.classgraph.MethodInfo;
import io.github.classgraph.MethodParameterInfo;
import io.github.classgraph.ScanResult;
import io.github.classgraph.TypeArgument;
import io.github.classgraph.TypeSignature;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A library's public surface, read by ClassGraph from its class files and never loaded: each public type with its
 * supertypes, so a member named through an interface it implements is matched too, and each public method with the
 * role its signature gives it.
 */
public record LibraryApi(List<LibraryType> types) {

    /** What a method's signature makes it. */
    public enum Role {
        /** Static, returning its own type or a direct subtype. */
        FACTORY,
        /** Instance, returning its own type or a direct subtype: a step of a chain. */
        BUILDER,
        /** Instance, no parameter, a result: a reach of state. */
        READER,
        /** Any other static method: what a bot calls without an instance. */
        STATIC,
        /** Any other instance method. */
        ACTION
    }

    /**
     * A public method of a library type.
     *
     * @param signature its generic signature as the class file holds it
     *                  ({@code <G:Ljava/lang/Object;>(Lcom/x/Params$Of<TG;…>;)Lcom/x/Do;}), empty when it has none
     * @param varargs   whether its last parameter is varargs, which a bare reference matches at every arity
     * @param throwing  a checked exception it declares, empty when none: no {@code Ref} can name such a method
     * @param unread    why {@code writtenAs} cannot read its parts back by name, as {@code CallShape} reads them (a
     *                  public no-argument {@code part()}, or {@code isPart()} for a boolean, per parameter); empty
     *                  when it can
     * @param parts     binary names of the library's own types its parameters hold, through containers and type
     *                  arguments, that a host writes only when a plugin declares them: neither an enum nor a
     *                  functional interface (a method reference, written whole); an array parameter by its type
     */
    public record LibraryMember(Member id, Role role, String signature, boolean varargs, String throwing,
                                String unread, List<String> parts) {

        public LibraryMember {
            signature = signature == null ? "" : signature;
            throwing = throwing == null ? "" : throwing;
            unread = unread == null ? "" : unread;
            parts = parts == null ? List.of() : List.copyOf(parts);
        }

        public LibraryMember(Member id, Role role) {
            this(id, role, "", false, "", "", List.of());
        }

        /** Whether the method declares type variables of its own, which javac infers from a target only. */
        public boolean generic() {
            return signature.startsWith("<");
        }
    }

    /**
     * A public type of the library.
     *
     * @param supertypes its own binary name and every supertype's, the library's or not
     */
    public record LibraryType(String name, boolean isEnum, Set<String> supertypes, List<LibraryMember> members) {

        public boolean has(Role role) {
            return members.stream().anyMatch(m -> m.role() == role);
        }
    }

    /** The public types of {@code entry}, a jar or a class directory. */
    public static LibraryApi read(Path entry) {
        try (ScanResult scan = new ClassGraph().enableClasspathEntries((Object) entry)
                .enableClassInfo().enableMethodInfo().enableExternalClasses().disableNestedJarScanning().scan()) {
            List<LibraryType> types = new ArrayList<>();
            for (ClassInfo type : scan.getAllClasses()) {
                if (type.isExternalClass() || !type.isPublic() || type.isAnnotation() || type.isSynthetic()) {
                    continue;
                }
                types.add(new LibraryType(type.getName(), type.isEnum(), supertypes(type, new LinkedHashSet<>()),
                        members(scan, type)));
            }
            return new LibraryApi(List.copyOf(types));
        }
    }

    private static List<LibraryMember> members(ScanResult scan, ClassInfo type) {
        List<LibraryMember> members = new ArrayList<>();
        Map<String, String> signatures = signatures(type);
        for (MethodInfo method : type.getDeclaredMethodInfo()) {
            if (!method.isPublic() || method.isSynthetic() || method.isBridge()
                    || type.isEnum() && method.isStatic() && (method.getName().equals("values")
                    || method.getName().equals("valueOf"))) {
                continue;
            }
            String descriptor = method.getTypeDescriptorString();
            members.add(new LibraryMember(new Member(type.getName(), method.getName(), descriptor),
                    role(scan, type, method, MethodTypeDesc.ofDescriptor(descriptor)),
                    signatures.get(method.getName() + descriptor), method.isVarArgs(), checked(scan, method),
                    unread(scan, type, method), parts(scan, method)));
        }
        return List.copyOf(members);
    }

    /**
     * The library's own types {@code method}'s parameters hold that need a declaration to be written, as cli's
     * {@code PluginValidator.unwritableParts} walks them (2026-12-21: shapes holding a {@code Finder} passed the
     * engine and failed {@code plugin validate}).
     */
    private static List<String> parts(ScanResult scan, MethodInfo method) {
        Set<String> parts = new LinkedHashSet<>();
        for (MethodParameterInfo parameter : method.getParameterInfo()) {
            parts(scan, parameter.getTypeSignatureOrTypeDescriptor(), parts);
        }
        return List.copyOf(parts);
    }

    private static void parts(ScanResult scan, TypeSignature type, Set<String> into) {
        switch (type) {
            case ArrayTypeSignature array -> into.add(array.toString());
            case ClassRefTypeSignature ref -> {
                ClassInfo info = scan.getClassInfo(ref.getFullyQualifiedClassName());
                boolean own = info != null && !info.isExternalClass();
                if (own && (info.isEnum() || functional(info))) {
                    // An enum is a constant; a method reference writes a functional interface whole.
                    return;
                }
                if (own) {
                    into.add(info.getName());
                }
                for (TypeArgument argument : ref.getTypeArguments()) {
                    if (argument.getTypeSignature() != null) {
                        parts(scan, argument.getTypeSignature(), into);
                    }
                }
            }
            // A primitive needs nothing; a type variable is left to plugin validate, which reads its bound.
            default -> { }
        }
    }

    /** Whether {@code type} is an interface of one abstract method, {@code Object}'s own restated aside. */
    private static boolean functional(ClassInfo type) {
        if (!type.isInterface()) {
            return false;
        }
        Set<String> abstracts = new LinkedHashSet<>();
        List<ClassInfo> declaring = new ArrayList<>(List.of(type));
        declaring.addAll(type.getAllSuperinterfaces());
        for (ClassInfo each : declaring) {
            for (MethodInfo method : each.getMethodInfo()) {
                String key = method.getName() + method.getTypeDescriptorString();
                if (method.isAbstract() && !OBJECT_METHODS.contains(key)) {
                    abstracts.add(key);
                }
            }
        }
        return abstracts.size() == 1;
    }

    private static final Set<String> OBJECT_METHODS = Set.of("equals(Ljava/lang/Object;)Z", "hashCode()I",
            "toString()Ljava/lang/String;");

    /** Why {@code type}'s values cannot be read back through {@code factory}'s parameter names; empty when they can. */
    private static String unread(ScanResult scan, ClassInfo type, MethodInfo factory) {
        if (!factory.isStatic() && !factory.isConstructor()) {
            return "it is an instance method, whose receiver has no name to read it by";
        }
        if (factory.isVarArgs()) {
            return "it is varargs";
        }
        for (MethodParameterInfo parameter : factory.getParameterInfo()) {
            String name = parameter.getName();
            if (name == null) {
                return "it was compiled without -parameters, so its parts have no names";
            }
            String part = parameter.getTypeDescriptor().toString();
            if (!readable(scan, type, name, parameter.getTypeDescriptor())) {
                return "its part " + name + " has no reader: " + type.getName() + " needs a public " + name
                        + "() answering a " + part;
            }
        }
        return "";
    }

    /** Whether {@code type} has a public no-argument {@code name()} (or {@code isName()}) answering a {@code part}. */
    private static boolean readable(ScanResult scan, ClassInfo type, String name, TypeSignature part) {
        String isName = "is" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (MethodInfo method : type.getMethodInfo()) {
            if ((method.getName().equals(name) || method.getName().equals(isName)) && method.isPublic()
                    && !method.isStatic() && method.getParameterInfo().isEmpty()
                    && assignable(scan, method.getTypeDescriptor().getResultType(), part)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a value of {@code from} goes where a {@code to} is taken, boxing aside, erasures compared. */
    private static boolean assignable(ScanResult scan, TypeSignature from, TypeSignature to) {
        String wanted = erasure(to);
        String given = erasure(from);
        if (wanted.equals(given) || wanted.equals(Object.class.getName()) && !(from instanceof BaseTypeSignature)) {
            return true;
        }
        ClassInfo info = scan.getClassInfo(given);
        if (info != null) {
            return supertypes(info, new LinkedHashSet<>()).contains(wanted);
        }
        try {
            ClassLoader platform = ClassLoader.getPlatformClassLoader();
            return Class.forName(wanted, false, platform).isAssignableFrom(Class.forName(given, false, platform));
        } catch (ClassNotFoundException unknown) {
            return false;
        }
    }

    private static String erasure(TypeSignature type) {
        return switch (type) {
            case BaseTypeSignature base -> base.getType().getName();
            case ClassRefTypeSignature ref -> ref.getFullyQualifiedClassName();
            case ArrayTypeSignature array -> array.toString();
            default -> Object.class.getName();
        };
    }

    /** The first checked exception {@code method} declares, empty when it declares none. */
    private static String checked(ScanResult scan, MethodInfo method) {
        for (String thrown : method.getThrownExceptionNames()) {
            ClassInfo info = scan.getClassInfo(thrown);
            boolean unchecked;
            if (info != null) {
                unchecked = info.extendsSuperclass(RuntimeException.class.getName())
                        || info.extendsSuperclass(Error.class.getName());
            } else {
                try {
                    // Outside the library (the JDK's own): its class is the platform's, loaded without running it.
                    Class<?> type = Class.forName(thrown, false, ClassLoader.getPlatformClassLoader());
                    unchecked = RuntimeException.class.isAssignableFrom(type) || Error.class.isAssignableFrom(type);
                } catch (ClassNotFoundException unknown) {
                    unchecked = false;
                }
            }
            if (!unchecked) {
                return thrown;
            }
        }
        return "";
    }

    /**
     * Each method's generic signature by name and descriptor, read off the class file's {@code Signature}
     * attributes; empty when the class file cannot be read, so every member is then typed by its descriptor.
     */
    private static Map<String, String> signatures(ClassInfo type) {
        Map<String, String> signatures = new HashMap<>();
        try {
            ClassModel model = ClassFile.of().parse(type.getResource().load());
            for (MethodModel method : model.methods()) {
                method.findAttribute(Attributes.signature()).ifPresent(signature -> signatures.put(
                        method.methodName().stringValue() + method.methodType().stringValue(),
                        signature.signature().stringValue()));
            }
        } catch (IOException | IllegalArgumentException unreadable) {
            // Typed by descriptors alone: a generic member's fix may then not compile, said by the build.
        }
        return signatures;
    }

    private static Role role(ScanResult scan, ClassInfo type, MethodInfo method, MethodTypeDesc descriptor) {
        String returned = descriptor.returnType().descriptorString();
        boolean own = returned.startsWith("L") && ownType(scan, type,
                returned.substring(1, returned.length() - 1).replace('/', '.'));
        if (method.isStatic()) {
            return own ? Role.FACTORY : Role.STATIC;
        }
        if (own) {
            return Role.BUILDER;
        }
        return descriptor.parameterCount() == 0 && !returned.equals("V") ? Role.READER : Role.ACTION;
    }

    /** Whether {@code returned} is {@code type} or a direct subtype of it. */
    private static boolean ownType(ScanResult scan, ClassInfo type, String returned) {
        if (returned.equals(type.getName())) {
            return true;
        }
        ClassInfo sub = scan.getClassInfo(returned);
        return sub != null && (sub.getSuperclass() != null && sub.getSuperclass().getName().equals(type.getName())
                || sub.getDirectSuperinterfaces().getNames().contains(type.getName()));
    }

    private static Set<String> supertypes(ClassInfo type, Set<String> into) {
        if (type == null || !into.add(type.getName())) {
            return into;
        }
        supertypes(type.getSuperclass(), into);
        for (ClassInfo implemented : type.getDirectSuperinterfaces()) {
            supertypes(implemented, into);
        }
        return into;
    }
}
