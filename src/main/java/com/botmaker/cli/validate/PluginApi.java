// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.plugin.api.meta.Migrate;
import io.github.classgraph.AnnotationInfo;
import io.github.classgraph.AnnotationInfoList;
import io.github.classgraph.ClassGraph;
import io.github.classgraph.ClassInfo;
import io.github.classgraph.FieldInfo;
import io.github.classgraph.MethodInfo;
import io.github.classgraph.ScanResult;

import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What one classpath entry of a plugin declares, read by ClassGraph from its class files and never loaded
 * (2026-12-16): a last release's jar names types the build checked may no longer have, and loading it would fail where
 * reading cannot. {@link MigrationCheck} and {@link RemovalCheck} read both the jar checked and the last release
 * through it, so both judge the same elements the same way.
 */
final class PluginApi {

    private static final String DEPRECATED = Deprecated.class.getName();
    private static final String DROPPED = Migrate.Dropped.class.getName();

    /** A type of the entry: its binary name, its enclosing type's, its flags, supertypes, marks and members. */
    record Type(String name, String outer, int flags, String superName, List<String> interfaces, boolean forRemoval,
                boolean dropped, List<Element> members) {

        boolean is(AccessFlag flag) {
            return (flags & flag.mask()) != 0;
        }

        /** Whether a bot's class may extend it, and so call its protected members. */
        boolean extendable() {
            return !is(AccessFlag.FINAL) && !is(AccessFlag.ENUM) && !is(AccessFlag.INTERFACE)
                    && members.stream().anyMatch(m -> m.kind() == Migrate.Kind.CONSTRUCTOR && m.visible());
        }

        /** The type itself as an element, for a rule or a mark of kind {@link Migrate.Kind#TYPE}. */
        Element element() {
            return new Element(Migrate.Kind.TYPE, name, "", "", List.of(), List.of(), forRemoval, dropped, flags, "");
        }
    }

    /**
     * A type, constructor, method or field.
     *
     * @param owner      the binary name of the type it is of (of itself, for a type)
     * @param name       a method's or field's name; empty for a type and a constructor
     * @param descriptor a method's or constructor's parameters as the class file writes them
     *                   ({@code (ILjava/lang/String;)}), empty for a field and a type: two elements are one when their
     *                   kind, owner, name and descriptor are
     * @param params     the parameters as a rule's source writes them: simple names, a type variable by its own
     * @param erased     the parameters' erased canonical names ({@code java.util.List}), an inner class's enclosing
     *                   instance left out
     * @param type       a member's own type as a descriptor: a field's, or a method's return
     */
    record Element(Migrate.Kind kind, String owner, String name, String descriptor, List<String> params,
                   List<String> erased, boolean forRemoval, boolean dropped, int flags, String type) {

        String key() {
            return kind + " " + owner + "#" + name + descriptor;
        }

        boolean visible() {
            return (flags & (AccessFlag.PUBLIC.mask() | AccessFlag.PROTECTED.mask())) != 0;
        }

        boolean isPublic() {
            return (flags & AccessFlag.PUBLIC.mask()) != 0;
        }

        boolean isStatic() {
            return (flags & AccessFlag.STATIC.mask()) != 0;
        }

        /** How the report names it: {@code a.Api#old(String)}, {@code new a.Api(String)}, {@code a.Api#NAME}. */
        String display() {
            String shown = owner.replace('$', '.');
            return switch (kind) {
                case TYPE -> shown;
                case CONSTRUCTOR -> "new " + shown + "(" + String.join(", ", params) + ")";
                case METHOD -> shown + "#" + name + "(" + String.join(", ", params) + ")";
                case FIELD -> shown + "#" + name;
            };
        }
    }

    private final Map<String, Type> types;

    private PluginApi(Map<String, Type> types) {
        this.types = types;
    }

    /** Every named type of {@code entries}, jars or classes directories; anonymous and local classes left out. */
    static PluginApi read(Path... entries) {
        Map<String, Type> types = new LinkedHashMap<>();
        try (ScanResult scan = new ClassGraph().enableClasspathEntries((Object[]) entries)
                .enableClassInfo().enableMethodInfo().enableFieldInfo().enableAnnotationInfo()
                .ignoreClassVisibility().ignoreMethodVisibility().ignoreFieldVisibility()
                // External classes on, or a supertype of another jar (the JDK's, a dependency's) reads as none.
                .enableExternalClasses().disableNestedJarScanning().scan()) {
            for (ClassInfo info : scan.getAllClasses()) {
                // An external class, read only to name a supertype (the JDK's among them), is none of these entries'.
                if (info.isExternalClass() || info.getResource() == null) continue;
                if (info.isAnonymousClass() || info.isLocalClass() || info.isSynthetic()) continue;
                Type type = type(info);
                types.put(type.name(), type);
            }
        }
        return new PluginApi(types);
    }

    Optional<Type> type(String name) {
        return Optional.ofNullable(types.get(name));
    }

    /**
     * A type of the running JDK by its binary name, with its methods and fields: found by the platform class loader,
     * which knows nothing of the plugin, and never initialised. Empty when the JDK has none.
     */
    static Optional<Type> platform(String name) {
        Class<?> found;
        try {
            found = Class.forName(name, false, ClassLoader.getPlatformClassLoader());
        } catch (ClassNotFoundException e) {
            return Optional.empty();
        }
        List<Element> members = new ArrayList<>();
        for (Method method : found.getDeclaredMethods()) {
            if (method.isSynthetic()) continue;
            List<ClassDesc> params = Stream.of(method.getParameterTypes()).map(PluginApi::described).toList();
            members.add(new Element(Migrate.Kind.METHOD, name, method.getName(),
                    params.stream().map(ClassDesc::descriptorString).collect(Collectors.joining("", "(", ")")),
                    params.stream().map(PluginApi::simple).toList(), params.stream().map(PluginApi::canonical).toList(),
                    false, false, method.getModifiers(), method.getReturnType().descriptorString()));
        }
        for (Field field : found.getDeclaredFields()) {
            if (field.isSynthetic()) continue;
            members.add(new Element(Migrate.Kind.FIELD, name, field.getName(), "", List.of(), List.of(), false, false,
                    field.getModifiers(), field.getType().descriptorString()));
        }
        return Optional.of(new Type(name, found.getDeclaringClass() == null ? null : found.getDeclaringClass().getName(),
                found.getModifiers(), found.getSuperclass() == null ? null : found.getSuperclass().getName(),
                Stream.of(found.getInterfaces()).map(Class::getName).toList(), false, false, List.copyOf(members)));
    }

    private static ClassDesc described(Class<?> type) {
        return ClassDesc.ofDescriptor(type.descriptorString());
    }

    /**
     * Every type, constructor, method and field a bot can name ({@code bot} saying which types it may): a type public
     * in each type it is in, a member public, or protected in a type a bot may extend.
     */
    List<Element> elements(Predicate<String> bot) {
        List<Element> out = new ArrayList<>();
        for (Type type : types.values()) {
            if (!nameable(type, bot)) continue;
            out.add(type.element());
            boolean extendable = type.extendable();
            for (Element member : type.members()) {
                boolean shown = (member.flags() & AccessFlag.PUBLIC.mask()) != 0
                        || extendable && (member.flags() & AccessFlag.PROTECTED.mask()) != 0;
                if (shown) out.add(member);
            }
        }
        return out;
    }

    private boolean nameable(Type type, Predicate<String> bot) {
        if (!bot.test(type.name().replace('$', '.'))) return false;
        for (Type at = type; at != null; at = outer(at)) {
            if (!at.is(AccessFlag.PUBLIC)) return false;
            if (at.outer() != null && !types.containsKey(at.outer())) return false;
        }
        return true;
    }

    /** The types {@code element} is in, innermost first: a type's enclosing ones, a member's owner and its enclosing ones. */
    List<Type> around(Element element) {
        List<Type> out = new ArrayList<>();
        Type owner = types.get(element.owner());
        for (Type at = owner == null ? null : element.kind() == Migrate.Kind.TYPE ? outer(owner) : owner; at != null;
             at = outer(at)) {
            out.add(at);
        }
        return out;
    }

    private Type outer(Type type) {
        return type.outer() == null ? null : types.get(type.outer());
    }

    // ---------------------------------------------------------------------------------------------
    // one class
    // ---------------------------------------------------------------------------------------------

    private static Type type(ClassInfo info) {
        String name = info.getName();
        // ClassGraph reads a nested class's flags from its InnerClasses entry: protected and static are there.
        int flags = info.getModifiers();
        String outer = info.isMemberClass() ? name.substring(0, name.lastIndexOf('$')) : null;
        boolean inner = outer != null && !info.isStatic() && !info.isInterfaceOrAnnotation() && !info.isEnum()
                && !info.isRecord();
        List<Element> members = new ArrayList<>();
        for (MethodInfo method : info.getDeclaredMethodAndConstructorInfo()) {
            if (method.isSynthetic() || method.isBridge() || method.getName().equals("<clinit>")) continue;
            members.add(method(name, method, inner));
        }
        for (FieldInfo field : info.getDeclaredFieldInfo()) {
            if (field.isSynthetic()) continue;
            members.add(new Element(Migrate.Kind.FIELD, name, field.getName(), "", List.of(), List.of(),
                    forRemoval(field.getAllAnnotationInfo()), dropped(field.getAllAnnotationInfo()),
                    field.getModifiers(), field.getTypeDescriptorString()));
        }
        ClassInfo superclass = info.getSuperclass();
        return new Type(name, outer, flags, superclass == null ? null : superclass.getName(),
                info.getDirectSuperinterfaces().getNames(), forRemoval(info.getAllAnnotationInfo()),
                dropped(info.getAllAnnotationInfo()), List.copyOf(members));
    }

    private static Element method(String owner, MethodInfo method, boolean inner) {
        boolean constructor = method.isConstructor();
        String full = method.getTypeDescriptorString();
        MethodTypeDesc desc = MethodTypeDesc.ofDescriptor(full);
        List<ClassDesc> raw = desc.parameterList();
        // An inner class's constructor takes its enclosing instance first; neither a rule nor its source writes it.
        List<ClassDesc> written = constructor && inner && !raw.isEmpty() ? raw.subList(1, raw.size()) : raw;
        String signature = method.getTypeSignatureString();
        List<String> params = Optional.ofNullable(signature)
                .map(s -> MethodSignature.parseFrom(s).arguments())
                .filter(generic -> generic.size() == written.size())
                .map(generic -> generic.stream().map(PluginApi::simple).toList())
                .orElseGet(() -> written.stream().map(PluginApi::simple).toList());
        AnnotationInfoList marks = method.getAllAnnotationInfo();
        return new Element(constructor ? Migrate.Kind.CONSTRUCTOR : Migrate.Kind.METHOD, owner,
                constructor ? "" : method.getName(), full.substring(0, full.indexOf(')') + 1), params,
                written.stream().map(PluginApi::canonical).toList(), forRemoval(marks), dropped(marks),
                method.getModifiers(), desc.returnType().descriptorString());
    }

    private static boolean forRemoval(AnnotationInfoList marks) {
        AnnotationInfo mark = marks.get(DEPRECATED);
        return mark != null && Boolean.TRUE.equals(mark.getParameterValues().getValue("forRemoval"));
    }

    private static boolean dropped(AnnotationInfoList marks) {
        return marks.get(DROPPED) != null;
    }

    /** As a rule's source writes it: {@code List}, {@code T}, {@code int[]}, {@code Inner}. */
    private static String simple(Signature signature) {
        return switch (signature) {
            case Signature.BaseTypeSig base -> ClassDesc.ofDescriptor(String.valueOf(base.baseType())).displayName();
            case Signature.ArrayTypeSig array -> simple(array.componentSignature()) + "[]";
            case Signature.TypeVarSig variable -> variable.identifier();
            case Signature.ClassTypeSig type -> simpleName(type.className().replace('/', '.'));
            default -> signature.signatureString();
        };
    }

    private static String simple(ClassDesc type) {
        if (type.isArray()) return simple(type.componentType()) + "[]";
        if (type.isPrimitive()) return type.displayName();
        return simpleName(binary(type));
    }

    private static String canonical(ClassDesc type) {
        if (type.isArray()) return canonical(type.componentType()) + "[]";
        if (type.isPrimitive()) return type.displayName();
        return binary(type).replace('$', '.');
    }

    private static String binary(ClassDesc type) {
        String descriptor = type.descriptorString();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }

    /** {@code a.Outer$Inner} → {@code Inner}. */
    static String simpleName(String binary) {
        return binary.substring(Math.max(binary.lastIndexOf('.'), binary.lastIndexOf('$')) + 1);
    }
}
