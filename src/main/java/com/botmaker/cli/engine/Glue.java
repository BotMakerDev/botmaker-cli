// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.plugin.api.palette.PaletteSteps;
import com.botmaker.plugin.api.value.CallSchema;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.PluginType;
import com.botmaker.plugin.api.value.Ref;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.CastExpression;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.CreationReference;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionMethodReference;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.FileASTRequestor;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.MethodReference;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.SuperMethodInvocation;
import org.eclipse.jdt.core.dom.TypeLiteral;
import org.eclipse.jdt.core.dom.TypeMethodReference;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * What a plugin module's sources say about its library, read through {@code botmaker-java}'s bound parser: every
 * method a method reference names (a shape, a {@code Ref}), every method or constructor called, the types declared
 * ({@code PluginType.value(X.class)}, {@code CallSchema.of(X.class)}), the palette step's offers and hidden names, and
 * the {@code Ref} constants. Members are as their binding resolves them: declaring type, name and erased descriptor.
 *
 * @param shapes        factories a type's declaration writes its values by: the first argument of a
 *                      {@code writtenAs…}, {@code builtBy} or {@code builtAs} step
 * @param referenced    methods and constructors a method reference names
 * @param called        methods and constructors called
 * @param declared      binary names of the types a {@code PluginType} or {@code CallSchema} declares
 * @param offered       binary names of the types the palette offers
 * @param hidden        {@code owner#name} of each member the palette hides; hidden goes by name, as the host's does
 * @param paletteNamed  methods any palette step names ({@code fills}, {@code entryPoint}, …)
 * @param refConstants  methods a {@code Ref} field holds
 * @param steps         every step of the glue where it is written, for the plugin window ({@link GlueStep})
 */
public record Glue(Set<Member> shapes, Set<Member> referenced,Set<Member> called, Set<String> declared, Set<String> offered,
                   Set<String> hidden, Set<Member> paletteNamed, Set<Member> refConstants, List<GlueStep> steps) {

    /** The glue of the sources under {@code sourceRoot}, bound against {@code classpath}. */
    public static Glue read(Path sourceRoot, List<String> classpath) {
        Reader reader = new Reader();
        GlueStep.Reader steps = new GlueStep.Reader(sourceRoot);
        parse(sourceRoot, classpath, (file, unit) -> {
            unit.accept(reader);
            steps.read(file, unit);
        });
        return new Glue(Set.copyOf(reader.shapes), Set.copyOf(reader.referenced),Set.copyOf(reader.called), Set.copyOf(reader.declared),
                Set.copyOf(reader.offered), Set.copyOf(reader.hidden), Set.copyOf(reader.paletteNamed),
                Set.copyOf(reader.refConstants), steps.steps());
    }

    /** Hands each {@code .java} file under {@code sourceRoot} to {@code each}, parsed with bindings. */
    static void parse(Path sourceRoot, List<String> classpath, BiConsumer<Path, CompilationUnit> each) {
        String[] files;
        try (Stream<Path> walk = Files.walk(sourceRoot)) {
            files = walk.filter(p -> p.toString().endsWith(".java")).map(Path::toString).sorted()
                    .toArray(String[]::new);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        SourceParser.bound(JavaLevel.LATEST, classpath, sourceRoot).createASTs(files, null, new String[0],
                new FileASTRequestor() {
                    @Override
                    public void acceptAST(String sourceFilePath, CompilationUnit unit) {
                        each.accept(Path.of(sourceFilePath), unit);
                    }
                }, null);
    }

    static final class Reader extends ASTVisitor {

        final Set<Member> shapes = new HashSet<>();
        final Set<Member> referenced = new HashSet<>();
        final Set<Member> called = new HashSet<>();
        final Set<String> declared = new HashSet<>();
        final Set<String> offered = new HashSet<>();
        final Set<String> hidden = new HashSet<>();
        final Set<Member> paletteNamed = new HashSet<>();
        final Set<Member> refConstants = new HashSet<>();

        @Override
        public boolean visit(ExpressionMethodReference node) {
            add(referenced, node.resolveMethodBinding());
            return true;
        }

        @Override
        public boolean visit(TypeMethodReference node) {
            add(referenced, node.resolveMethodBinding());
            return true;
        }

        @Override
        public boolean visit(CreationReference node) {
            add(referenced, node.resolveMethodBinding());
            return true;
        }

        @Override
        public boolean visit(ClassInstanceCreation node) {
            add(called, node.resolveConstructorBinding());
            return true;
        }

        @Override
        public boolean visit(SuperMethodInvocation node) {
            add(called, node.resolveMethodBinding());
            return true;
        }

        @Override
        public boolean visit(MethodInvocation node) {
            IMethodBinding method = node.resolveMethodBinding();
            add(called, method);
            if (method == null) {
                return true;
            }
            String owner = owner(method);
            List<?> arguments = node.arguments();
            if (owner.equals(PluginType.class.getName()) || owner.equals(ComponentType.class.getName())
                    || owner.equals(CallSchema.class.getName())) {
                typeLiteral(arguments).ifPresent(declared::add);
            } else if (isShapeStep(method) && !arguments.isEmpty()) {
                Member factory = reference((Expression) arguments.getFirst());
                if (factory != null) {
                    shapes.add(factory);
                }
            } else if (owner.equals(PaletteSteps.class.getName())) {
                if (method.getName().equals(StepName.OFFER.id())) {
                    typeLiteral(arguments).ifPresent(offered::add);
                }
                for (Object argument : arguments) {
                    Member named = reference((Expression) argument);
                    if (named == null) {
                        continue;
                    }
                    paletteNamed.add(named);
                    if (method.getName().equals(StepName.HIDDEN.id())) {
                        hidden.add(named.owner() + "#" + named.name());
                    }
                }
            }
            return true;
        }

        @Override
        public boolean visit(FieldDeclaration node) {
            ITypeBinding type = node.getType().resolveBinding();
            if (type == null || !isRef(type.getErasure())) {
                return true;
            }
            for (Object fragment : node.fragments()) {
                Expression initializer = ((VariableDeclarationFragment) fragment).getInitializer();
                Member held = initializer == null ? null : reference(initializer);
                if (held != null) {
                    refConstants.add(held);
                }
            }
            return true;
        }

        /** A step of a type's declaration that names the factory its values are written by. */
        static boolean isShapeStep(IMethodBinding method) {
            ITypeBinding owner = method.getMethodDeclaration().getDeclaringClass();
            String name = method.getName();
            return owner != null && owner.getPackage() != null
                    && owner.getPackage().getName().equals(PluginType.class.getPackageName())
                    && (name.startsWith(StepName.WRITTEN_AS.id()) || name.equals(StepName.BUILT_BY.id())
                            || name.equals(StepName.BUILT_AS.id()));
        }

        /** Whether {@code type} is the contract's {@code Ref} or implements it; {@link GlueStep} reads refs alike. */
        static boolean isRef(ITypeBinding type) {
            String name = type.getBinaryName();
            if (name != null && (name.equals(Ref.class.getName()) || name.startsWith(Ref.class.getName() + "$"))) {
                return true;
            }
            for (ITypeBinding implemented : type.getInterfaces()) {
                if (isRef(implemented.getErasure())) {
                    return true;
                }
            }
            return false;
        }

        private static Optional<String> typeLiteral(List<?> arguments) {
            return arguments.isEmpty() || !(arguments.getFirst() instanceof TypeLiteral literal)
                    ? Optional.empty()
                    : Optional.ofNullable(literal.getType().resolveBinding())
                            .map(t -> t.getErasure().getBinaryName());
        }

        private static void add(Set<Member> into, IMethodBinding binding) {
            Member member = member(binding);
            if (member != null) {
                into.add(member);
            }
        }
    }

    /** Whether the method is a step of a type's declaration that names the factory its values are written by. */
    static boolean shapeStep(IMethodBinding method) {
        return Reader.isShapeStep(method);
    }

    /** The method a reference names, seen through casts and parentheses; null for any other expression. */
    static Member reference(Expression expression) {
        Expression bare = expression;
        while (bare instanceof CastExpression || bare instanceof ParenthesizedExpression) {
            bare = bare instanceof CastExpression cast ? cast.getExpression()
                    : ((ParenthesizedExpression) bare).getExpression();
        }
        if (bare instanceof MethodInvocation call) {
            return byParts(call);
        }
        return bare instanceof MethodReference ref ? member(binding(ref)) : null;
    }

    /**
     * {@code Ref.member(Owner.class, "name", Parameter.class…)}, the one factory a reference cannot name (a static
     * and an instance method of one name and arity): the owner's method of that name and those parameters.
     */
    private static Member byParts(MethodInvocation call) {
        IMethodBinding step = call.resolveMethodBinding();
        List<?> arguments = call.arguments();
        if (step == null || !step.getName().equals("member") || arguments.size() < 2
                || !Ref.class.getName().equals(step.getMethodDeclaration().getDeclaringClass().getBinaryName())
                || !(arguments.getFirst() instanceof TypeLiteral owner)
                || !(arguments.get(1) instanceof StringLiteral name)) {
            return null;
        }
        ITypeBinding type = owner.getType().resolveBinding();
        if (type == null) {
            return null;
        }
        List<String> parameters = new ArrayList<>();
        for (Object argument : arguments.subList(2, arguments.size())) {
            ITypeBinding parameter = argument instanceof TypeLiteral literal ? literal.getType().resolveBinding() : null;
            if (parameter == null) {
                return null;
            }
            parameters.add(parameter.getErasure().getBinaryName());
        }
        for (IMethodBinding method : type.getDeclaredMethods()) {
            if (method.getName().equals(name.getLiteralValue()) && Arrays.stream(method.getParameterTypes())
                    .map(p -> p.getErasure().getBinaryName()).toList().equals(parameters)) {
                return member(method);
            }
        }
        return null;
    }

    private static IMethodBinding binding(MethodReference ref) {
        return switch (ref.getNodeType()) {
            case ASTNode.EXPRESSION_METHOD_REFERENCE -> ((ExpressionMethodReference) ref).resolveMethodBinding();
            case ASTNode.TYPE_METHOD_REFERENCE -> ((TypeMethodReference) ref).resolveMethodBinding();
            case ASTNode.CREATION_REFERENCE -> ((CreationReference) ref).resolveMethodBinding();
            default -> null;
        };
    }

    /** The member a binding resolves to, its generic declaration erased; null when it did not resolve. */
    static Member member(IMethodBinding binding) {
        if (binding == null) {
            return null;
        }
        IMethodBinding declaration = binding.getMethodDeclaration();
        ITypeBinding owner = declaration.getDeclaringClass();
        if (owner == null || owner.getErasure().getBinaryName() == null) {
            return null;
        }
        StringBuilder descriptor = new StringBuilder("(");
        for (ITypeBinding parameter : declaration.getParameterTypes()) {
            descriptor(parameter, descriptor);
        }
        descriptor(declaration.getReturnType(), descriptor.append(')'));
        return new Member(owner.getErasure().getBinaryName(),
                declaration.isConstructor() ? "<init>" : declaration.getName(), descriptor.toString());
    }

    private static String owner(IMethodBinding binding) {
        ITypeBinding owner = binding.getMethodDeclaration().getDeclaringClass();
        String name = owner == null ? null : owner.getErasure().getBinaryName();
        return name == null ? "" : name;
    }

    /** Appends the JVM spelling of {@code type}'s erasure. */
    private static void descriptor(ITypeBinding type, StringBuilder into) {
        ITypeBinding erased = type.getErasure();
        while (erased.isArray()) {
            into.append('[');
            erased = erased.getComponentType().getErasure();
        }
        if (erased.isPrimitive()) {
            into.append(switch (erased.getName()) {
                case "boolean" -> 'Z';
                case "byte" -> 'B';
                case "char" -> 'C';
                case "short" -> 'S';
                case "int" -> 'I';
                case "long" -> 'J';
                case "float" -> 'F';
                case "double" -> 'D';
                default -> 'V';
            });
            return;
        }
        String binary = erased.getBinaryName();
        into.append('L').append((binary == null ? Object.class.getName() : binary).replace('.', '/')).append(';');
    }
}
