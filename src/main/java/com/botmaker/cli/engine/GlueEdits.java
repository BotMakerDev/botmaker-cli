// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import com.botmaker.cli.engine.LibraryApi.LibraryMember;
import com.botmaker.cli.engine.LibraryApi.LibraryType;
import com.botmaker.cli.engine.LibraryApi.Role;
import com.botmaker.java.grammar.SourceFormatter;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.plugin.api.DeclaredPlugin;
import com.botmaker.plugin.api.PaletteHolder;
import com.botmaker.plugin.api.TypeHolder;
import com.botmaker.plugin.api.catalog.Category;
import com.botmaker.plugin.api.value.CallSchema;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.DeclaredCall;
import com.botmaker.plugin.api.value.Ref;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.CastExpression;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionMethodReference;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.MarkerAnnotation;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.ParameterizedType;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TagElement;
import org.eclipse.jdt.core.dom.TextElement;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.TypeLiteral;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Writes a gap's fix, or a {@link Point}, into a plugin module's sources through JDT trees (plan
 * {@code 2026-12-19-plugin-engine.md} phase 7). The sources are parsed once with bindings; every fix of a session goes
 * into one rewrite per file, and {@link #write} saves them. Each fix is the least glue that clears its gap:
 *
 * <ul>
 *   <li>a factory of a declared type, or every factory of a type no declaration names: a part declared by it,
 *       {@code ComponentType.part(Owner.class).writtenAs(Owner::factory)}, in the {@code TypeHolder}'s
 *       {@code components()};</li>
 *   <li>a chain step or factory the glue never reaches, an overload with no reference: a typed {@code Ref} constant
 *       in {@code LibraryRefs}, beside the plugin's class;</li>
 *   <li>a type the palette neither offers nor hides: an {@code offer} step on the {@code PaletteHolder}'s chain.</li>
 * </ul>
 *
 * <p>A part's parts are read by name, as {@code writtenAs(factory)} always reads them; a factory whose parameters have
 * no accessor of the same name is refused by the plugin's own tests, never silently written.
 */
public final class GlueEdits {

    /** The class a fix adds {@code Ref} constants and new schemas to. */
    public static final String REFS = "LibraryRefs";

    /**
     * A file a session wrote.
     *
     * @param before its text before, null when the session created it
     */
    public record Written(Path file, String before) {

        /** Puts the file back as it was. */
        public void restore() throws IOException {
            if (before == null) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, before);
            }
        }
    }

    private record Found(Source source, TypeDeclaration type) {
    }

    private static final class Source {
        final Path file;
        final String text;
        final CompilationUnit unit;
        final ASTRewrite rewrite;
        final boolean created;
        final Set<String> imports = new LinkedHashSet<>();
        boolean changed;

        Source(Path file, String text, CompilationUnit unit, boolean created) {
            this.file = file;
            this.text = text;
            this.unit = unit;
            this.rewrite = ASTRewrite.create(unit.getAST());
            this.created = created;
        }

        AST ast() {
            return unit.getAST();
        }
    }

    private final PluginModel model;
    private final Map<Path, Source> sources = new LinkedHashMap<>();
    private final Map<TypeDeclaration, Set<String>> fieldNames = new HashMap<>();
    private final Map<TypeDeclaration, ASTNode> lastField = new HashMap<>();
    private final Map<TypeDeclaration, Consumer<Expression>> components = new HashMap<>();
    private final Map<Expression, MethodInvocation> chainTops = new HashMap<>();
    private Found refs;

    private GlueEdits(PluginModel model) {
        this.model = model;
    }

    /** A session over {@code model}'s plugin sources, parsed with bindings against its classpath. */
    public static GlueEdits open(PluginModel model) {
        GlueEdits edits = new GlueEdits(model);
        Glue.parse(PluginModel.sources(model.module()), model.classpath(), (file, unit) -> {
            try {
                edits.sources.put(file, new Source(file, Files.readString(file), unit, false));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        return edits;
    }

    /**
     * Writes {@code gap}'s fix into the session.
     *
     * @return one line per declaration written
     * @throws IllegalStateException with the reason when the gap has no fix the engine can write
     */
    public List<String> fix(Gap gap) {
        LibraryType type = model.type(gap.member().owner())
                .orElseThrow(() -> new IllegalStateException("the library has no type " + gap.member().owner()));
        return switch (gap.kind()) {
            case UNREADABLE_TYPE -> {
                List<LibraryMember> factories = type.members().stream()
                        .filter(m -> m.role() == Role.FACTORY && !model.hidden(type, m)).toList();
                // Refused before the first is written, so a type is shaped whole or not at all.
                factories.stream().filter(m -> overloaded(type, m)).forEach(GlueEdits::typable);
                yield factories.stream().map(m -> shape(type, m)).toList();
            }
            case UNSHAPED_FACTORY -> List.of(model.glue().declared().contains(type.name())
                    ? shape(type, member(type, gap)) : ref(member(type, gap)));
            case UNSHAPED_BUILDER, NO_REF -> List.of(ref(member(type, gap)));
            case NOT_IN_PALETTE -> List.of(offer(type));
            case UNKNOWN -> throw new IllegalStateException("no fix for a gap of an unknown kind");
        };
    }

    /**
     * Writes {@code point} as its step on the type's {@code CallSchema}, a new schema in {@link #REFS} when the
     * plugin has none.
     *
     * @return what was written, empty when the schema states it already
     */
    public Optional<String> point(Point point) {
        List<Member> calls = point.calls().stream().map(LibraryMember::id).toList();
        point.calls().forEach(GlueEdits::typable);
        Source schemaSource = null;
        MethodInvocation schema = null;
        for (Source source : sources.values()) {
            schema = schemaOf(source.unit, point.owner());
            if (schema != null) {
                schemaSource = source;
                break;
            }
        }
        String shown = point.step() + "(" + String.join(", ", calls.stream().map(GlueEdits::shown).toList()) + ")";
        if (schema == null) {
            Found holder = refs();
            Source source = holder.source();
            AST ast = source.ast();
            MethodInvocation of = ast.newMethodInvocation();
            of.setExpression(name(source, CallSchema.class.getName()));
            of.setName(ast.newSimpleName("of"));
            of.arguments().add(typeLiteral(source, point.owner()));
            MethodInvocation step = step(source, point, of);
            ParameterizedType type = ast.newParameterizedType(ast.newSimpleType(name(source,
                    CallSchema.class.getName())));
            type.typeArguments().add(ast.newSimpleType(name(source, point.owner())));
            String field = fieldName(holder.type(), upper(Point.simpleName(point.owner())) + "_SCHEMA");
            insertField(source, holder.type(), field(ast, type, field, step));
            // A schema is a value of the plugin's own: the host reads it only where the plugin's edits call it.
            return Optional.of("schema " + REFS + "." + field + " " + shown + ", which the host reads only where"
                    + " the plugin's edits call " + field + ".set(…)");
        }
        // The chain the schema is built by, its steps from the first.
        Expression top = schema;
        while (top.getParent() instanceof MethodInvocation outer && outer.getExpression() == top) {
            if (outer.getName().getIdentifier().equals(point.step()) && sameCalls(outer.arguments(), calls)) {
                return Optional.empty();
            }
            top = outer;
        }
        appendStep(schemaSource, top, step(schemaSource, point, null));
        return Optional.of(shown + " on the schema in " + relative(schemaSource.file));
    }

    /** Saves every file the session changed or created; on a failure, puts back those already saved. */
    public List<Written> write() throws IOException {
        Map<Path, String> texts = new LinkedHashMap<>();
        for (Source source : sources.values()) {
            if (!source.changed) {
                continue;
            }
            imports(source);
            Document document = new Document(source.text);
            try {
                source.rewrite.rewriteAST(document, SourceFormatter.rewriteOptions(JavaLevel.LATEST)).apply(document);
            } catch (BadLocationException e) {
                throw new IOException("cannot write " + source.file + ": " + e.getMessage(), e);
            }
            texts.put(source.file, document.get());
        }
        List<Written> written = new ArrayList<>();
        try {
            for (Map.Entry<Path, String> text : texts.entrySet()) {
                Source source = sources.get(text.getKey());
                Written file = new Written(source.file, source.created ? null : source.text);
                Files.writeString(source.file, text.getValue());
                written.add(file);
            }
        } catch (IOException e) {
            restore(written);
            throw e;
        }
        return List.copyOf(written);
    }

    /** Puts every file back, each one tried whatever the others do; the first failure is thrown after. */
    public static void restore(List<Written> written) throws IOException {
        IOException failed = null;
        for (Written file : written) {
            try {
                file.restore();
            } catch (IOException e) {
                if (failed == null) {
                    failed = e;
                } else {
                    failed.addSuppressed(e);
                }
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    // --- the three fixes ------------------------------------------------------------------------------------------

    private String shape(LibraryType type, LibraryMember factory) {
        Found holder = implementing(TypeHolder.class.getName(), type.name()).orElseThrow(() ->
                new IllegalStateException(
                "the plugin declares no TypeHolder (.types(…)): declare one, then fix again"));
        Source source = holder.source();
        Consumer<Expression> component = components(holder);
        AST ast = source.ast();
        MethodInvocation part = ast.newMethodInvocation();
        part.setExpression(name(source, ComponentType.class.getName()));
        part.setName(ast.newSimpleName("part"));
        part.arguments().add(typeLiteral(source, type.name()));
        MethodInvocation written = ast.newMethodInvocation();
        written.setExpression(part);
        written.setName(ast.newSimpleName("writtenAs"));
        Expression reference = reference(source, factory);
        written.arguments().add(overloaded(type, factory) ? cast(source, factory, reference) : reference);
        ParameterizedType declared = ast.newParameterizedType(ast.newSimpleType(name(source,
                DeclaredCall.class.getName())));
        declared.typeArguments().add(ast.newSimpleType(name(source, type.name())));
        String field = fieldName(holder.type(), base(factory));
        insertField(source, holder.type(), field(ast, declared, field, written));
        component.accept(ast.newSimpleName(field));
        return "shape " + shown(factory.id()) + " as " + holder.type().getName() + "." + field;
    }

    private String ref(LibraryMember member) {
        Found holder = refs();
        Source source = holder.source();
        String field = fieldName(holder.type(), base(member));
        insertField(source, holder.type(), field(source.ast(), refType(source, member), field,
                reference(source, member)));
        return "Ref " + shown(member.id()) + " as " + REFS + "." + field;
    }

    private String offer(LibraryType type) {
        Found holder = implementing(PaletteHolder.class.getName(), type.name()).orElseThrow(() ->
                new IllegalStateException(
                "the plugin declares no PaletteHolder (.palette(…)): declare one, then fix again"));
        MethodDeclaration palette = method(holder.type(), "palette");
        Expression chain = palette == null ? null : returned(palette);
        if (chain == null) {
            throw new IllegalStateException(holder.type().getName() + ".palette() is not one return of a"
                    + " PaletteSteps chain: offer " + type.name() + " there yourself");
        }
        Source source = holder.source();
        AST ast = source.ast();
        String simple = Point.simpleName(type.name());
        MethodInvocation category = ast.newMethodInvocation();
        category.setExpression(name(source, Category.class.getName()));
        category.setName(ast.newSimpleName("of"));
        category.arguments().add(literal(ast, simple.toLowerCase(Locale.ROOT)));
        category.arguments().add(literal(ast, simple));
        MethodInvocation offer = ast.newMethodInvocation();
        offer.setName(ast.newSimpleName("offer"));
        offer.arguments().add(typeLiteral(source, type.name()));
        offer.arguments().add(category);
        appendStep(source, chain, offer);
        return "offer " + type.name() + " in " + holder.type().getName() + ".palette()";
    }

    // --- finding --------------------------------------------------------------------------------------------------

    private static LibraryMember member(LibraryType type, Gap gap) {
        return type.members().stream().filter(m -> m.id().equals(gap.member())).findFirst()
                .orElseThrow(() -> new IllegalStateException("the library has no member " + gap.member()));
    }

    private static boolean overloaded(LibraryType type, LibraryMember member) {
        return type.members().stream().filter(m -> m.id().name().equals(member.id().name())).count() > 1;
    }

    /**
     * The class implementing {@code holder} that a fix about {@code owner} goes into: the one already naming
     * {@code owner} by class literal, else one naming a type of its package, else the first.
     */
    private Optional<Found> implementing(String holder, String owner) {
        List<Found> holders = new ArrayList<>();
        for (Source source : sources.values()) {
            source.unit.accept(new ASTVisitor() {
                @Override
                public boolean visit(TypeDeclaration type) {
                    if (type.resolveBinding() != null && implementsHolder(type.resolveBinding(), holder)) {
                        holders.add(new Found(source, type));
                    }
                    return true;
                }
            });
        }
        String ownerPackage = owner.substring(0, Math.max(owner.lastIndexOf('.'), 0));
        return holders.stream().filter(h -> names(h.type(), owner::equals)).findFirst()
                .or(() -> holders.stream().filter(h -> names(h.type(),
                        n -> n.startsWith(ownerPackage + ".") && n.indexOf('.', ownerPackage.length() + 1) < 0))
                        .findFirst())
                .or(() -> holders.stream().findFirst());
    }

    /** Whether {@code type} holds a class literal of a type whose binary name {@code test} accepts. */
    private static boolean names(TypeDeclaration type, Predicate<String> test) {
        boolean[] found = new boolean[1];
        type.accept(new ASTVisitor() {
            @Override
            public boolean visit(TypeLiteral literal) {
                ITypeBinding named = literal.getType().resolveBinding();
                found[0] |= named != null && named.getErasure().getBinaryName() != null
                        && test.test(named.getErasure().getBinaryName());
                return false;
            }
        });
        return found[0];
    }

    /** Whether {@code type}, or a class or interface above it, implements {@code holder}. */
    private static boolean implementsHolder(ITypeBinding type, String holder) {
        if (type == null) {
            return false;
        }
        if (holder.equals(type.getErasure().getBinaryName())) {
            return true;
        }
        for (ITypeBinding implemented : type.getInterfaces()) {
            if (implementsHolder(implemented, holder)) {
                return true;
            }
        }
        return !type.isInterface() && implementsHolder(type.getSuperclass(), holder);
    }

    /** {@link #REFS} beside the plugin's class, created when absent. */
    private Found refs() {
        if (refs != null) {
            return refs;
        }
        Found plugin = null;
        for (Source source : sources.values()) {
            for (Object each : source.unit.types()) {
                if (each instanceof TypeDeclaration type && type.resolveBinding() != null
                        && type.resolveBinding().getSuperclass() != null && DeclaredPlugin.class.getName()
                        .equals(type.resolveBinding().getSuperclass().getErasure().getBinaryName())) {
                    plugin = new Found(source, type);
                }
            }
        }
        if (plugin == null) {
            throw new IllegalStateException("no class of the sources extends DeclaredPlugin: no place for " + REFS);
        }
        Path file = plugin.source().file.resolveSibling(REFS + ".java");
        Source source = sources.get(file);
        if (source == null) {
            PackageDeclaration pkg = plugin.source().unit.getPackage();
            String text = newRefs(pkg == null ? "" : pkg.getName().getFullyQualifiedName());
            source = new Source(file, text, SourceParser.parse(JavaLevel.LATEST, text), true);
            sources.put(file, source);
        }
        for (Object each : source.unit.types()) {
            if (each instanceof TypeDeclaration type && type.getName().getIdentifier().equals(REFS)) {
                refs = new Found(source, type);
                return refs;
            }
        }
        throw new IllegalStateException(file + " declares no class " + REFS);
    }

    private static String newRefs(String pkg) {
        AST ast = AST.newAST(AST.getJLSLatest(), false);
        CompilationUnit unit = ast.newCompilationUnit();
        if (!pkg.isEmpty()) {
            PackageDeclaration declaration = ast.newPackageDeclaration();
            declaration.setName(ast.newName(pkg));
            unit.setPackage(declaration);
        }
        TypeDeclaration type = ast.newTypeDeclaration();
        type.setJavadoc(ast.newJavadoc());
        TagElement summary = ast.newTagElement();
        TextElement text = ast.newTextElement();
        text.setText("The library's members this plugin names by reference, written by botmaker plugin fix.");
        summary.fragments().add(text);
        type.getJavadoc().tags().add(summary);
        type.setName(ast.newSimpleName(REFS));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        MethodDeclaration hidden = ast.newMethodDeclaration();
        hidden.setConstructor(true);
        hidden.setName(ast.newSimpleName(REFS));
        hidden.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PRIVATE_KEYWORD));
        hidden.setBody(ast.newBlock());
        type.bodyDeclarations().add(hidden);
        unit.types().add(type);
        return SourceFormatter.format(JavaLevel.LATEST, unit.toString());
    }

    /** {@code CallSchema.of(Owner.class)} in {@code unit}, null when absent. */
    private static MethodInvocation schemaOf(CompilationUnit unit, String owner) {
        MethodInvocation[] found = new MethodInvocation[1];
        unit.accept(new ASTVisitor() {
            @Override
            public boolean visit(MethodInvocation node) {
                IMethodBinding method = node.resolveMethodBinding();
                if (found[0] == null && method != null && node.getName().getIdentifier().equals("of")
                        && CallSchema.class.getName().equals(method.getMethodDeclaration().getDeclaringClass()
                        .getErasure().getBinaryName())
                        && !node.arguments().isEmpty() && node.arguments().getFirst() instanceof TypeLiteral literal
                        && literal.getType().resolveBinding() != null
                        && owner.equals(literal.getType().resolveBinding().getErasure().getBinaryName())) {
                    found[0] = node;
                }
                return found[0] == null;
            }
        });
        return found[0];
    }

    private static boolean sameCalls(List<?> arguments, List<Member> calls) {
        if (arguments.size() != calls.size()) {
            return false;
        }
        for (int i = 0; i < calls.size(); i++) {
            Member written = Glue.reference((Expression) arguments.get(i));
            Member call = calls.get(i);
            if (written == null || !written.owner().equals(call.owner()) || !written.name().equals(call.name())
                    || !written.parameters().equals(call.parameters())) {
                return false;
            }
        }
        return true;
    }

    private static MethodDeclaration method(TypeDeclaration type, String name) {
        for (MethodDeclaration method : type.getMethods()) {
            if (method.getName().getIdentifier().equals(name) && method.parameters().isEmpty()) {
                return method;
            }
        }
        return null;
    }

    /** What a method's body returns, when its body is that one {@code return}. */
    private static Expression returned(MethodDeclaration method) {
        List<?> statements = method.getBody() == null ? List.of() : method.getBody().statements();
        return statements.size() == 1 && statements.getFirst() instanceof ReturnStatement ret
                ? ret.getExpression() : null;
    }

    // --- writing --------------------------------------------------------------------------------------------------

    /** How a part is added to {@code holder}'s {@code components()}: its {@code List.of}, or a new method. */
    private Consumer<Expression> components(Found holder) {
        Consumer<Expression> known = components.get(holder.type());
        if (known != null) {
            return known;
        }
        Source source = holder.source();
        AST ast = source.ast();
        MethodDeclaration present = method(holder.type(), "components");
        Consumer<Expression> adder;
        if (present != null) {
            if (!(returned(present) instanceof MethodInvocation list) || !isListOf(list)) {
                throw new IllegalStateException(holder.type().getName() + ".components() is not one return"
                        + " List.of(…): add the part there yourself");
            }
            ListRewrite arguments = source.rewrite.getListRewrite(list, MethodInvocation.ARGUMENTS_PROPERTY);
            adder = e -> arguments.insertLast(e, null);
        } else {
            MethodInvocation list = ast.newMethodInvocation();
            list.setExpression(name(source, List.class.getName()));
            list.setName(ast.newSimpleName("of"));
            MethodDeclaration method = ast.newMethodDeclaration();
            MarkerAnnotation override = ast.newMarkerAnnotation();
            override.setTypeName(ast.newSimpleName(Override.class.getSimpleName()));
            method.modifiers().add(override);
            method.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
            ParameterizedType component = ast.newParameterizedType(ast.newSimpleType(name(source,
                    ComponentType.class.getName())));
            component.typeArguments().add(ast.newWildcardType());
            ParameterizedType returns = ast.newParameterizedType(ast.newSimpleType(name(source,
                    List.class.getName())));
            returns.typeArguments().add(component);
            method.setReturnType2(returns);
            method.setName(ast.newSimpleName("components"));
            method.setBody(ast.newBlock());
            ReturnStatement ret = ast.newReturnStatement();
            ret.setExpression(list);
            method.getBody().statements().add(ret);
            source.rewrite.getListRewrite(holder.type(), TypeDeclaration.BODY_DECLARATIONS_PROPERTY)
                    .insertLast(method, null);
            adder = e -> list.arguments().add(e);
        }
        components.put(holder.type(), adder);
        return adder;
    }

    private static boolean isListOf(MethodInvocation invocation) {
        IMethodBinding method = invocation.resolveMethodBinding();
        return method != null && invocation.getName().getIdentifier().equals("of")
                && List.class.getName().equals(method.getMethodDeclaration().getDeclaringClass().getErasure()
                .getBinaryName());
    }

    /** {@code point}'s step, on {@code receiver} when given, else left for {@link #appendStep} to chain. */
    private MethodInvocation step(Source source, Point point, Expression receiver) {
        AST ast = source.ast();
        MethodInvocation step = ast.newMethodInvocation();
        step.setExpression(receiver);
        step.setName(ast.newSimpleName(point.step()));
        for (LibraryMember call : point.calls()) {
            step.arguments().add(cast(source, call, reference(source, call)));
        }
        return step;
    }

    /** Chains {@code step} after {@code top}, after any step this session already chained there. */
    private void appendStep(Source source, Expression top, MethodInvocation step) {
        MethodInvocation chained = chainTops.get(top);
        step.setExpression(chained != null ? chained : (Expression) source.rewrite.createMoveTarget(top));
        source.rewrite.replace(top, step, null);
        chainTops.put(top, step);
        source.changed = true;
    }

    private void insertField(Source source, TypeDeclaration type, FieldDeclaration field) {
        ListRewrite body = source.rewrite.getListRewrite(type, TypeDeclaration.BODY_DECLARATIONS_PROPERTY);
        ASTNode after = lastField.get(type);
        if (after == null) {
            for (Object each : type.bodyDeclarations()) {
                if (each instanceof FieldDeclaration present) {
                    after = present;
                }
            }
        }
        if (after == null) {
            body.insertFirst(field, null);
        } else {
            body.insertAfter(field, after, null);
        }
        lastField.put(type, field);
        source.changed = true;
    }

    private static FieldDeclaration field(AST ast, Type type, String name, Expression initializer) {
        VariableDeclarationFragment fragment = ast.newVariableDeclarationFragment();
        fragment.setName(ast.newSimpleName(name));
        fragment.setInitializer(initializer);
        FieldDeclaration field = ast.newFieldDeclaration(fragment);
        field.setType(type);
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        return field;
    }

    /** A free field name of {@code type} from {@code base}: {@code GREETING_TO}, then {@code GREETING_TO_2}. */
    private String fieldName(TypeDeclaration type, String base) {
        Set<String> taken = fieldNames.computeIfAbsent(type, t -> {
            Set<String> names = new HashSet<>();
            for (FieldDeclaration field : t.getFields()) {
                for (Object fragment : field.fragments()) {
                    names.add(((VariableDeclarationFragment) fragment).getName().getIdentifier());
                }
            }
            return names;
        });
        String name = base;
        for (int n = 2; !taken.add(name); n++) {
            name = base + "_" + n;
        }
        return name;
    }

    private static String base(LibraryMember member) {
        return upper(Point.simpleName(member.id().owner())) + "_" + upper(member.id().name());
    }

    /** {@code loudlyThen} as {@code LOUDLY_THEN}. */
    private static String upper(String camel) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < camel.length(); i++) {
            char c = camel.charAt(i);
            if (i > 0 && Character.isUpperCase(c) && !Character.isUpperCase(camel.charAt(i - 1))) {
                out.append('_');
            }
            out.append(Character.toUpperCase(c));
        }
        return out.toString();
    }

    private Expression reference(Source source, LibraryMember member) {
        ExpressionMethodReference reference = source.ast().newExpressionMethodReference();
        reference.setExpression(name(source, member.id().owner()));
        reference.setName(source.ast().newSimpleName(member.id().name()));
        return reference;
    }

    private CastExpression cast(Source source, LibraryMember member, Expression reference) {
        CastExpression cast = source.ast().newCastExpression();
        cast.setType(refType(source, member));
        cast.setExpression(reference);
        return cast;
    }

    /**
     * The {@code Ref} interface that types {@code member}, its erased types boxed: {@code Ref.Of1<String, Greeting>}
     * for {@code Greeting.to(String)}, the receiver first for an instance method.
     */
    private Type refType(Source source, LibraryMember member) {
        AST ast = source.ast();
        MethodTypeDesc descriptor = MethodTypeDesc.ofDescriptor(member.id().descriptor());
        List<Type> arguments = new ArrayList<>();
        if (member.role() != Role.FACTORY && member.role() != Role.STATIC) {
            arguments.add(ast.newSimpleType(name(source, member.id().owner())));
        }
        for (ClassDesc parameter : descriptor.parameterList()) {
            arguments.add(type(source, parameter, true));
        }
        boolean isVoid = descriptor.returnType().descriptorString().equals("V");
        int count = arguments.size();
        typable(member);
        if (!isVoid) {
            arguments.add(type(source, descriptor.returnType(), true));
        }
        Type ref = ast.newSimpleType(ast.newName(name(source, Ref.class.getName()).getFullyQualifiedName() + "."
                + (isVoid ? "Void" : "Of") + count));
        if (arguments.isEmpty()) {
            return ref;
        }
        ParameterizedType typed = ast.newParameterizedType(ref);
        typed.typeArguments().addAll(arguments);
        return typed;
    }

    /** Refuses a member no {@code Ref} interface has room for: over ten values, or over four for a {@code void}. */
    private static void typable(LibraryMember member) {
        MethodTypeDesc descriptor = MethodTypeDesc.ofDescriptor(member.id().descriptor());
        int count = descriptor.parameterCount()
                + (member.role() != Role.FACTORY && member.role() != Role.STATIC ? 1 : 0);
        boolean isVoid = descriptor.returnType().descriptorString().equals("V");
        if (count > (isVoid ? 4 : 10)) {
            throw new IllegalStateException(shown(member.id()) + " takes " + count + " values: no Ref interface"
                    + " has as many");
        }
    }

    private Type type(Source source, ClassDesc desc, boolean boxed) {
        AST ast = source.ast();
        if (desc.isArray()) {
            int dimensions = 0;
            ClassDesc element = desc;
            while (element.isArray()) {
                element = element.componentType();
                dimensions++;
            }
            return ast.newArrayType(type(source, element, false), dimensions);
        }
        if (desc.isPrimitive()) {
            String primitive = desc.displayName();
            if (!boxed) {
                return ast.newPrimitiveType(PrimitiveType.toCode(primitive));
            }
            return ast.newSimpleType(ast.newSimpleName(switch (primitive) {
                case "int" -> "Integer";
                case "char" -> "Character";
                default -> Character.toUpperCase(primitive.charAt(0)) + primitive.substring(1);
            }));
        }
        String descriptor = desc.descriptorString();
        return ast.newSimpleType(name(source, descriptor.substring(1, descriptor.length() - 1).replace('/', '.')));
    }

    private TypeLiteral typeLiteral(Source source, String binary) {
        TypeLiteral literal = source.ast().newTypeLiteral();
        literal.setType(source.ast().newSimpleType(name(source, binary)));
        return literal;
    }

    private static StringLiteral literal(AST ast, String value) {
        StringLiteral literal = ast.newStringLiteral();
        literal.setLiteralValue(value);
        return literal;
    }

    /**
     * {@code binary}'s name in {@code source}: its top-level class imported and named simply ({@code Outer.Inner}),
     * or written in full when another import or a type of the file takes that simple name.
     */
    private Name name(Source source, String binary) {
        int dollar = binary.indexOf('$');
        String top = dollar < 0 ? binary : binary.substring(0, dollar);
        String nested = binary.substring(top.length()).replace('$', '.');
        String simple = top.substring(top.lastIndexOf('.') + 1);
        if (importable(source, top, simple)) {
            source.imports.add(top);
            return source.ast().newName(simple + nested);
        }
        return source.ast().newName(top + nested);
    }

    private static boolean importable(Source source, String top, String simple) {
        for (Object each : source.unit.imports()) {
            ImportDeclaration declared = (ImportDeclaration) each;
            String name = declared.getName().getFullyQualifiedName();
            if (!declared.isOnDemand() && !declared.isStatic() && name.endsWith("." + simple) && !name.equals(top)) {
                return false;
            }
        }
        for (String pending : source.imports) {
            if (pending.endsWith("." + simple) && !pending.equals(top)) {
                return false;
            }
        }
        for (Object each : source.unit.types()) {
            if (((AbstractTypeDeclaration) each).getName().getIdentifier().equals(simple)) {
                return false;
            }
        }
        return true;
    }

    /** Adds each import the session's names need that the file neither has nor needs. */
    private static void imports(Source source) {
        Set<String> present = new HashSet<>();
        for (Object each : source.unit.imports()) {
            present.add(((ImportDeclaration) each).getName().getFullyQualifiedName());
        }
        PackageDeclaration pkg = source.unit.getPackage();
        String own = pkg == null ? "" : pkg.getName().getFullyQualifiedName();
        ListRewrite list = source.rewrite.getListRewrite(source.unit, CompilationUnit.IMPORTS_PROPERTY);
        for (String name : source.imports) {
            String packageOf = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : "";
            if (present.contains(name) || packageOf.equals("java.lang") || packageOf.equals(own)) {
                continue;
            }
            ImportDeclaration declaration = source.ast().newImportDeclaration();
            declaration.setName(source.ast().newName(name));
            list.insertLast(declaration, null);
            present.add(name);
        }
    }

    private Path relative(Path file) {
        return PluginModel.sources(model.module()).relativize(file);
    }

    /** {@code Greeting::to}, as a person writes it. */
    private static String shown(Member member) {
        return Point.simpleName(member.owner()) + "::" + member.name();
    }
}
