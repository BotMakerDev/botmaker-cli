// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import com.botmaker.plugin.api.PluginDeclaration;
import com.botmaker.plugin.api.catalog.Category;
import com.botmaker.plugin.api.palette.PaletteSteps;
import com.botmaker.plugin.api.value.CallSchema;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.PluginType;
import com.botmaker.plugin.api.value.Ref;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.EnumDeclaration;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.RecordDeclaration;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.TypeLiteral;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One step of a plugin's glue where it is written (plan {@code 2026-12-19-plugin-project.md} phase 4): what the plugin
 * window lists per type and per kind, each with its line so a read-only one jumps to it.
 *
 * @param kind    the kind of glue
 * @param step    the step's name as written ({@code writtenAs}, {@code label}, {@code exclusive}), a {@code Ref}
 *                constant's or a holder field's name, or the holder's simple name
 * @param type    the library type it is about, its binary name; empty for a read-only surface
 * @param members the library members it names, in the order written
 * @param words   its text arguments as written: a label, a reason, an offer's category id, icon and description
 * @param file    its file below the plugin module ({@code src/main/java/…})
 * @param line    its line in that file, from 1
 */
public record GlueStep(GlueKind kind, String step, String type, List<Member> members, List<String> words, String file,
                       int line) {

    public GlueStep {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(step, "step");
        type = type == null ? "" : type;
        members = members == null ? List.of() : List.copyOf(members);
        words = words == null ? List.of() : List.copyOf(words);
        Objects.requireNonNull(file, "file");
    }

    /** The step by its name in the contract; {@link StepName#UNKNOWN} for a kind whose names are the plugin's own. */
    public StepName named() {
        return switch (kind) {
            case TYPES, CALL_FACTS, PALETTE -> StepName.fromId(step);
            default -> StepName.UNKNOWN;
        };
    }

    /** The declaration steps whose holders are values; every other but types and palette is a window's. */
    private static final Set<String> VALUE_STEPS = Set.of("values", "pools");
    private static final Set<String> EDITABLE_STEPS = Set.of("types", "palette");

    /** Reads the steps of each file it is given, then {@link #steps()}; one pass with {@link Glue}'s reader. */
    static final class Reader {

        private final Path sourceRoot;
        private final List<GlueStep> steps = new ArrayList<>();
        /** Each source type by binary name, and where it is: a read-only holder lists its fields from there. */
        private final Map<String, Where> declarations = new HashMap<>();
        /** Each read-only holder named by a declaration step, with the step's kind and where the step is. */
        private final List<Held> holders = new ArrayList<>();

        private record Where(AbstractTypeDeclaration type, CompilationUnit unit, String file) {
        }

        private record Held(GlueKind kind, String holder, String file, int line) {
        }

        Reader(Path sourceRoot) {
            this.sourceRoot = sourceRoot;
        }

        void read(Path path, CompilationUnit unit) {
            String file = ("src/main/java/" + sourceRoot.relativize(path)).replace('\\', '/');
            unit.accept(new ASTVisitor() {
                @Override
                public boolean visit(TypeDeclaration node) {
                    remember(node);
                    return true;
                }

                @Override
                public boolean visit(EnumDeclaration node) {
                    remember(node);
                    return true;
                }

                @Override
                public boolean visit(RecordDeclaration node) {
                    remember(node);
                    return true;
                }

                private void remember(AbstractTypeDeclaration node) {
                    ITypeBinding binding = node.resolveBinding();
                    if (binding != null && binding.getBinaryName() != null) {
                        declarations.put(binding.getBinaryName(), new Where(node, unit, file));
                    }
                }

                @Override
                public boolean visit(FieldDeclaration node) {
                    for (Object fragment : node.fragments()) {
                        Expression initializer = ((VariableDeclarationFragment) fragment).getInitializer();
                        Member held = initializer == null ? null : refHeld(node, initializer);
                        if (held != null) {
                            steps.add(new GlueStep(GlueKind.REFS,
                                    ((VariableDeclarationFragment) fragment).getName().getIdentifier(), held.owner(),
                                    List.of(held), List.of(), file, unit.getLineNumber(
                                            ((VariableDeclarationFragment) fragment).getName().getStartPosition())));
                        }
                    }
                    return true;
                }

                @Override
                public boolean visit(MethodInvocation node) {
                    step(node, unit, file);
                    return true;
                }
            });
        }

        private static Member refHeld(FieldDeclaration node, Expression initializer) {
            ITypeBinding type = node.getType().resolveBinding();
            return type != null && Glue.Reader.isRef(type.getErasure()) ? Glue.reference(initializer) : null;
        }

        private void step(MethodInvocation node, CompilationUnit unit, String file) {
            IMethodBinding method = node.resolveMethodBinding();
            if (method == null) {
                return;
            }
            ITypeBinding declaring = method.getMethodDeclaration().getDeclaringClass();
            String owner = declaring == null || declaring.getErasure().getBinaryName() == null ? ""
                    : declaring.getErasure().getBinaryName();
            String name = method.getName();
            int line = unit.getLineNumber(node.getName().getStartPosition());
            List<?> arguments = node.arguments();
            if (owner.equals(PluginType.class.getName()) || owner.equals(ComponentType.class.getName())) {
                literal(arguments).ifPresent(t -> steps.add(new GlueStep(GlueKind.TYPES, name, t, List.of(),
                        List.of(), file, line)));
            } else if (Glue.shapeStep(method)) {
                steps.add(new GlueStep(GlueKind.TYPES, name, declaredType(node.getExpression()),
                        references(arguments), List.of(), file, line));
            } else if (owner.equals(CallSchema.class.getName())) {
                if (name.equals("of")) {
                    return;
                }
                steps.add(new GlueStep(GlueKind.CALL_FACTS, name, declaredType(node.getExpression()),
                        references(arguments), List.of(), file, line));
            } else if (owner.equals(PaletteSteps.class.getName())) {
                if (name.equals("of")) {
                    return;
                }
                List<Member> named = references(arguments);
                String type = name.equals(StepName.OFFER.id()) ? literal(arguments).orElse("")
                        : named.isEmpty() ? "" : named.getFirst().owner();
                steps.add(new GlueStep(GlueKind.PALETTE, name, type, named, words(arguments), file, line));
            } else if (owner.equals(PluginDeclaration.class.getName()) && !EDITABLE_STEPS.contains(name)) {
                GlueKind kind = VALUE_STEPS.contains(name) ? GlueKind.VALUES : GlueKind.WINDOWS;
                boolean any = false;
                for (Object argument : arguments) {
                    if (argument instanceof TypeLiteral literal && literal.getType().resolveBinding() != null) {
                        holders.add(new Held(kind, literal.getType().resolveBinding().getErasure().getBinaryName(),
                                file, line));
                        any = true;
                    }
                }
                if (!any) {
                    steps.add(new GlueStep(kind, name, "", List.of(), List.of(), file, line));
                }
            }
        }

        /** The steps read, each read-only holder listed by its fields where it is a source of the plugin. */
        List<GlueStep> steps() {
            List<GlueStep> all = new ArrayList<>(steps);
            for (Held held : holders) {
                Where where = declarations.get(held.holder());
                String simple = held.holder().substring(held.holder().lastIndexOf('.') + 1);
                if (where == null) {
                    all.add(new GlueStep(held.kind(), simple, "", List.of(), List.of(), held.file(), held.line()));
                    continue;
                }
                boolean any = false;
                for (Object body : where.type().bodyDeclarations()) {
                    if (body instanceof FieldDeclaration field) {
                        for (Object fragment : field.fragments()) {
                            all.add(new GlueStep(held.kind(),
                                    ((VariableDeclarationFragment) fragment).getName().getIdentifier(), "",
                                    List.of(), List.of(simple), where.file(),
                                    where.unit().getLineNumber(
                                            ((VariableDeclarationFragment) fragment).getName().getStartPosition())));
                            any = true;
                        }
                    }
                }
                if (!any) {
                    all.add(new GlueStep(held.kind(), simple, "", List.of(), List.of(), where.file(),
                            where.unit().getLineNumber(where.type().getName().getStartPosition())));
                }
            }
            return List.copyOf(all);
        }

        private static List<Member> references(List<?> arguments) {
            List<Member> named = new ArrayList<>();
            for (Object argument : arguments) {
                Member member = Glue.reference((Expression) argument);
                if (member != null) {
                    named.add(member);
                }
            }
            return named;
        }

        /** The text arguments, a {@code Category.of(id, …)} given by its id. */
        private static List<String> words(List<?> arguments) {
            List<String> words = new ArrayList<>();
            for (Object argument : arguments) {
                if (argument instanceof StringLiteral literal) {
                    words.add(literal.getLiteralValue());
                } else if (argument instanceof MethodInvocation call && call.resolveMethodBinding() != null
                        && Category.class.getName().equals(call.resolveMethodBinding().getMethodDeclaration()
                        .getDeclaringClass().getErasure().getBinaryName())
                        && !call.arguments().isEmpty() && call.arguments().getFirst() instanceof StringLiteral id) {
                    words.add(id.getLiteralValue());
                }
            }
            return words;
        }

        /** The type a declaration chain or a schema is of: the class literal of the chain's first call. */
        private static String declaredType(Expression receiver) {
            Expression at = receiver;
            while (at instanceof MethodInvocation call) {
                if (call.getExpression() == null || !(call.getExpression() instanceof MethodInvocation)) {
                    return literal(call.arguments()).orElse("");
                }
                at = call.getExpression();
            }
            return "";
        }

        private static Optional<String> literal(List<?> arguments) {
            return arguments.isEmpty() || !(arguments.getFirst() instanceof TypeLiteral literal)
                    ? Optional.empty()
                    : Optional.ofNullable(literal.getType().resolveBinding())
                            .map(t -> t.getErasure().getBinaryName());
        }
    }
}
