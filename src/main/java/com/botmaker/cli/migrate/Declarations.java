// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.migrate;

import com.botmaker.plugin.api.meta.Migrate;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.ArrayType;
import org.eclipse.jdt.core.dom.BodyDeclaration;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.EnumConstantDeclaration;
import org.eclipse.jdt.core.dom.EnumDeclaration;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.NameQualifiedType;
import org.eclipse.jdt.core.dom.ParameterizedType;
import org.eclipse.jdt.core.dom.QualifiedType;
import org.eclipse.jdt.core.dom.SimpleType;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Finds an element's declaration in a parsed source by what the class file says of it: its owner's binary name, its
 * kind, name and parameters' simple types. Read without bindings, so it works on a file of the last release that no
 * longer compiles with this one.
 */
final class Declarations {

    private Declarations() {}

    /** The file an owner's top-level type is declared in, below the source root: {@code a/b/C.java} for {@code a.b.C$D}. */
    static String file(String owner) {
        int nested = owner.indexOf('$');
        String top = nested < 0 ? owner : owner.substring(0, nested);
        return top.replace('.', '/') + ".java";
    }

    /** The type {@code owner} names in {@code unit}, nested ones by their path. */
    static Optional<AbstractTypeDeclaration> type(CompilationUnit unit, String owner) {
        String simple = owner.substring(owner.lastIndexOf('.') + 1);
        String[] path = simple.split("\\$");
        List<?> in = unit.types();
        AbstractTypeDeclaration found = null;
        for (String name : path) {
            found = null;
            for (Object each : in) {
                if (each instanceof AbstractTypeDeclaration type && type.getName().getIdentifier().equals(name)) {
                    found = type;
                    break;
                }
            }
            if (found == null) return Optional.empty();
            in = found.bodyDeclarations();
        }
        return Optional.ofNullable(found);
    }

    /**
     * The declaration of the element in {@code unit}: a type, a method or constructor, a {@link FieldDeclaration}
     * holding the field, or an enum's {@link EnumConstantDeclaration}.
     */
    static Optional<BodyDeclaration> find(CompilationUnit unit, String owner, Migrate.Kind kind, String name,
                                          List<String> params) {
        AbstractTypeDeclaration type = type(unit, owner).orElse(null);
        if (type == null) return Optional.empty();
        if (kind == Migrate.Kind.TYPE) return Optional.of(type);
        if (kind == Migrate.Kind.FIELD && type instanceof EnumDeclaration enumeration) {
            for (Object each : enumeration.enumConstants()) {
                EnumConstantDeclaration constant = (EnumConstantDeclaration) each;
                if (constant.getName().getIdentifier().equals(name)) return Optional.of(constant);
            }
        }
        for (Object each : type.bodyDeclarations()) {
            switch (each) {
                case FieldDeclaration field when kind == Migrate.Kind.FIELD -> {
                    if (fragment(field, name) != null) return Optional.of(field);
                }
                case MethodDeclaration method when method.isConstructor() == (kind == Migrate.Kind.CONSTRUCTOR) -> {
                    boolean named = kind == Migrate.Kind.CONSTRUCTOR || method.getName().getIdentifier().equals(name);
                    if (named && params(method).equals(params)) return Optional.of(method);
                }
                default -> { }
            }
        }
        return Optional.empty();
    }

    /** The fragment of {@code field} that declares {@code name}, or {@code null}. */
    static VariableDeclarationFragment fragment(FieldDeclaration field, String name) {
        for (Object each : field.fragments()) {
            VariableDeclarationFragment fragment = (VariableDeclarationFragment) each;
            if (fragment.getName().getIdentifier().equals(name)) return fragment;
        }
        return null;
    }

    /** A method's parameters as a rule's signature writes them: simple erased names, a varargs one as an array. */
    static List<String> params(MethodDeclaration method) {
        List<String> out = new ArrayList<>();
        for (Object each : method.parameters()) {
            SingleVariableDeclaration param = (SingleVariableDeclaration) each;
            String type = simple(param.getType());
            out.add(param.isVarargs() ? type + "[]" : type);
        }
        return out;
    }

    /** {@code java.util.List<String>} → {@code List}, {@code a.Outer.Inner[]} → {@code Inner[]}. */
    static String simple(Type type) {
        return switch (type) {
            case ParameterizedType parameterized -> simple(parameterized.getType());
            case ArrayType array -> simple(array.getElementType()) + "[]".repeat(array.getDimensions());
            case SimpleType plain -> last(plain.getName().getFullyQualifiedName());
            case QualifiedType qualified -> qualified.getName().getIdentifier();
            case NameQualifiedType qualified -> qualified.getName().getIdentifier();
            default -> type.toString();
        };
    }

    private static String last(String qualified) {
        return qualified.substring(qualified.lastIndexOf('.') + 1);
    }
}
