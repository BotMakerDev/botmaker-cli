// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import io.github.classgraph.ClassGraph;
import io.github.classgraph.ClassInfo;
import io.github.classgraph.MethodInfo;
import io.github.classgraph.ScanResult;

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
     */
    public record LibraryMember(Member id, Role role, String signature, boolean varargs, String throwing) {

        public LibraryMember {
            signature = signature == null ? "" : signature;
            throwing = throwing == null ? "" : throwing;
        }

        public LibraryMember(Member id, Role role) {
            this(id, role, "", false, "");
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
                    signatures.get(method.getName() + descriptor), method.isVarArgs(), checked(scan, method)));
        }
        return List.copyOf(members);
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
