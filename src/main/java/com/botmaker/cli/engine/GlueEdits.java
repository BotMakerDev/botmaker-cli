// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.engine;

import com.botmaker.cli.WholeFile;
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
import com.botmaker.plugin.api.palette.PaletteSteps;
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
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.MarkerAnnotation;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.ParameterizedType;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TagElement;
import org.eclipse.jdt.core.dom.TextElement;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.TypeLiteral;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.WildcardType;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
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
import java.util.function.BiConsumer;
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
 * <p>{@link #apply} writes a {@link GlueEdit}, what the author decides that is no gap's fix (plan
 * {@code 2026-12-19-plugin-project.md} phase 3): a palette step added or taken off its chain, a part added or removed,
 * a schema step removed, a line of {@link CheckFile#PATH}.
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
                WholeFile.write(file, before);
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
    private final Set<MethodInvocation> removed = new HashSet<>();
    private final Set<GlueEdit> applied = new HashSet<>();
    /** Types this session wrote a shape of, declared once {@link #write} saves them. */
    private final Set<String> shapedTypes = new HashSet<>();
    private Found refs;
    private Check check;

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
                // A factory holding a part no declaration writes stays a gap of its own, refused when fixed; with
                // none left, the first one is tried, so its reason is the answer.
                List<LibraryMember> writable = factories.stream().filter(m -> unwritable(type, m).isEmpty()).toList();
                List<LibraryMember> shaped = writable.isEmpty() ? factories : writable;
                // Refused before the first is written, so a type is shaped whole or not at all.
                shaped.stream().filter(m -> overloaded(type, m)).forEach(GlueEdits::typable);
                yield shaped.stream().map(m -> shape(type, m)).toList();
            }
            case UNSHAPED_FACTORY -> List.of(model.glue().declared().contains(type.name())
                    ? shape(type, member(type, gap)) : ref(member(type, gap)));
            case UNSHAPED_BUILDER, NO_REF -> List.of(ref(member(type, gap)));
            case NOT_IN_PALETTE -> List.of(offer(type, null));
            case UNKNOWN -> throw new IllegalStateException("no fix for a gap of an unknown kind");
        };
    }

    /**
     * The gaps of {@code gaps} whose fix the engine writes alone, each after those before it, as one edit fixing them
     * all would (plan {@code 2026-12-19-plugin-project.md} phase 7, the window's *Fix the easy ones*). Nothing is
     * saved: the fixes are written into a session that is dropped.
     */
    public static List<Gap> easy(PluginModel model, List<Gap> gaps) {
        if (gaps.isEmpty()) {
            return List.of();
        }
        GlueEdits session;
        try {
            session = open(model);
        } catch (RuntimeException unreadable) {
            // The view still shows the gaps; with no dry run, none is offered as easy.
            return List.of();
        }
        List<Gap> easy = new ArrayList<>();
        for (Gap gap : gaps) {
            if (gap.kind().status() == GapStatus.CHOICE) {
                // Whether a member is in the palette is the author's call: no fix is easy, offering is one answer.
                continue;
            }
            try {
                if (!session.fix(gap).isEmpty()) {
                    easy.add(gap);
                }
            } catch (RuntimeException e) {
                // Not easy: the person fixes it, its reason shown when they try.
            }
        }
        return List.copyOf(easy);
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
        String shown = point.step().id() + "(" + String.join(", ", calls.stream().map(GlueEdits::shown).toList()) + ")";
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
            if (outer.getName().getIdentifier().equals(point.step().id()) && sameCalls(outer.arguments(), calls)) {
                return Optional.empty();
            }
            top = outer;
        }
        appendStep(schemaSource, top, step(schemaSource, point, null));
        return Optional.of(shown + " on the schema in " + relative(schemaSource.file));
    }

    /**
     * Writes {@code edit} into the session (plan {@code 2026-12-19-plugin-project.md} phase 3).
     *
     * @return what was written, empty when the glue says it already
     * @throws IllegalStateException with the reason when the engine cannot write it
     */
    public Optional<String> apply(GlueEdit edit) {
        // The checks below read the sources as opened: an edit this session wrote already is so already.
        if (!applied.add(edit)) {
            return Optional.empty();
        }
        return switch (edit) {
            case GlueEdit.Hide hide -> hide(hide);
            case GlueEdit.Show show -> removeSteps(StepName.HIDDEN, sameName(show.member()), "hidden step of",
                    show.member());
            case GlueEdit.Label label -> label(label);
            case GlueEdit.Lead lead -> lead(lead);
            case GlueEdit.EntryPoint entry -> entry.on() ? entryPoint(entry.member())
                    : removeSteps(StepName.ENTRY_POINT, sameName(entry.member()), "entryPoint step of", entry.member());
            case GlueEdit.Fills fills -> fills(fills);
            case GlueEdit.Offer offer -> model.glue().offered().contains(offer.owner()) ? Optional.empty()
                    : Optional.of(offer(libraryType(offer.owner()), offer.category()));
            case GlueEdit.Drop drop -> removeSteps(StepName.OFFER, s -> offered(s, drop.owner()), "offer of",
                    Member.type(drop.owner()));
            case GlueEdit.AddShape add -> addShape(add.factory());
            case GlueEdit.RemoveShape remove -> removeShape(remove.factory());
            case GlueEdit.RemoveFact remove -> removeFact(remove.point());
            case GlueEdit.AddFact add -> point(add.point());
            case GlueEdit.Fix fix -> {
                // A gap the model no longer has is fixed already: writing its fix again would repeat the step.
                boolean open = model.gaps().stream().anyMatch(g -> g.kind() == fix.gap().kind()
                        && g.member().equals(fix.gap().member()));
                List<String> written = open ? fix(fix.gap()) : List.of();
                yield written.isEmpty() ? Optional.empty() : Optional.of(String.join("; ", written));
            }
            case GlueEdit.Dismiss dismiss -> dismiss(dismiss.member(), dismiss.reason());
            case GlueEdit.Undismiss undismiss -> dismiss(undismiss.member(), null);
        };
    }

    /** Saves every file the session changed or created, each whole; on a failure, puts back those already saved. */
    public List<Written> write() throws IOException {
        Map<Path, String> texts = new LinkedHashMap<>();
        if (check != null && check.changed) {
            texts.put(check.file, String.join("\n", check.lines) + (check.lines.isEmpty() ? "" : "\n"));
        }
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
                Written file = source != null ? new Written(source.file, source.created ? null : source.text)
                        : new Written(check.file, check.before);
                Files.createDirectories(file.file().getParent());
                WholeFile.write(file.file(), text.getValue());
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
        if (!factory.unread().isEmpty()) {
            // writtenAs reads each part by its parameter's name; the declaration would fail the plugin's class load.
            throw new IllegalStateException(shown(factory.id()) + " cannot be read back by writtenAs: "
                    + factory.unread() + "; write the shape with an accessor per part");
        }
        Optional<String> undeclared = unwritable(type, factory);
        if (undeclared.isPresent()) {
            // plugin validate's value-types check would refuse it: no host could write the shape's value.
            throw new IllegalStateException(shown(factory.id()) + " holds " + undeclared.get()
                    + ", which the plugin declares nowhere, so no host could write it: declare "
                    + Point.simpleName(undeclared.get()) + " first, then fix again");
        }
        shapedTypes.add(type.name());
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
        written.setName(ast.newSimpleName(StepName.WRITTEN_AS.id()));
        written.arguments().add(inferredReference(source, factory));
        ParameterizedType declared = ast.newParameterizedType(ast.newSimpleType(name(source,
                DeclaredCall.class.getName())));
        declared.typeArguments().add(ast.newSimpleType(name(source, type.name())));
        String field = fieldName(holder.type(), base(factory));
        insertField(source, holder.type(), field(ast, declared, field, written));
        component.accept(ast.newSimpleName(field));
        return "shape " + shown(factory.id()) + " as " + holder.type().getName() + "." + field;
    }

    /**
     * The first of {@code factory}'s parts that neither the plugin declares nor this session shaped, nor is a
     * supertype of one that is: the type itself counts, so a factory may hold its own type.
     */
    private Optional<String> unwritable(LibraryType type, LibraryMember factory) {
        Set<String> declared = new HashSet<>(model.glue().declared());
        declared.addAll(shapedTypes);
        declared.add(type.name());
        Set<String> writable = new HashSet<>();
        for (String name : declared) {
            writable.add(name);
            model.type(name).ifPresent(t -> writable.addAll(t.supertypes()));
        }
        return factory.parts().stream().filter(p -> !writable.contains(p)).findFirst();
    }

    private String ref(LibraryMember member) {
        Found holder = refs();
        Source source = holder.source();
        String field = fieldName(holder.type(), base(member));
        insertField(source, holder.type(), field(source.ast(), refType(source, member), field,
                reference(source, member)));
        return "Ref " + shown(member.id()) + " as " + REFS + "." + field;
    }

    /** Offers {@code type} under the category of id {@code category}, or, when null, one named after the type. */
    private String offer(LibraryType type, String category) {
        Palette palette = palette(type.name(), "offer " + type.name());
        Source source = palette.source();
        AST ast = source.ast();
        String simple = Point.simpleName(type.name());
        MethodInvocation filed = ast.newMethodInvocation();
        filed.setExpression(name(source, Category.class.getName()));
        filed.setName(ast.newSimpleName("of"));
        filed.arguments().add(literal(ast, category != null ? category : simple.toLowerCase(Locale.ROOT)));
        if (category == null) {
            filed.arguments().add(literal(ast, simple));
        }
        MethodInvocation offer = ast.newMethodInvocation();
        offer.setName(ast.newSimpleName(StepName.OFFER.id()));
        offer.arguments().add(typeLiteral(source, type.name()));
        offer.arguments().add(filed);
        appendStep(source, palette.chain(), offer);
        return "offer " + type.name() + " in " + palette.where();
    }

    // --- the edits that are no gap's fix --------------------------------------------------------------------------

    /** The palette holder's chain a step about {@code owner} goes on, and its file. */
    private record Palette(Source source, Expression chain, String where) {
    }

    private Palette palette(String owner, String what) {
        Found holder = implementing(PaletteHolder.class.getName(), owner).orElseThrow(() ->
                new IllegalStateException(
                "the plugin declares no PaletteHolder (.palette(…)): declare one, then try again"));
        MethodDeclaration palette = method(holder.type(), "palette");
        Expression chain = palette == null ? null : returned(palette);
        if (chain == null) {
            throw new IllegalStateException(holder.type().getName() + ".palette() is not one return of a"
                    + " PaletteSteps chain: " + what + " there yourself");
        }
        return new Palette(holder.source(), chain, holder.type().getName() + ".palette()");
    }

    /** A {@code PaletteSteps} step of the sources, and the file it sits in. */
    private record Step(Source source, MethodInvocation step) {
    }

    /** Every {@code PaletteSteps} step called {@code name} in the sources, in file order. */
    private List<Step> paletteSteps(StepName name) {
        List<Step> steps = new ArrayList<>();
        for (Source source : sources.values()) {
            source.unit.accept(new ASTVisitor() {
                @Override
                public boolean visit(MethodInvocation node) {
                    IMethodBinding method = node.resolveMethodBinding();
                    if (method != null && node.getName().getIdentifier().equals(name.id())
                            && PaletteSteps.class.getName().equals(method.getMethodDeclaration().getDeclaringClass()
                            .getErasure().getBinaryName())) {
                        steps.add(new Step(source, node));
                    }
                    return true;
                }
            });
        }
        return steps;
    }

    /** The member a step's first argument names by reference, null when it names none. */
    private static Member first(MethodInvocation step) {
        return step.arguments().isEmpty() ? null : Glue.reference((Expression) step.arguments().getFirst());
    }

    /** A step whose first argument names {@code member}'s name, any overload: palette steps go by name. */
    private static Predicate<MethodInvocation> sameName(Member member) {
        return step -> {
            Member named = first(step);
            return named != null && named.owner().equals(member.owner()) && named.name().equals(member.name());
        };
    }

    /** A step whose first argument names {@code member} itself, this overload. */
    private static Predicate<MethodInvocation> same(Member member) {
        return step -> {
            Member named = first(step);
            return named != null && named.owner().equals(member.owner()) && named.name().equals(member.name())
                    && named.parameters().equals(member.parameters());
        };
    }

    private static boolean offered(MethodInvocation step, String owner) {
        return !step.arguments().isEmpty() && step.arguments().getFirst() instanceof TypeLiteral literal
                && literal.getType().resolveBinding() != null
                && owner.equals(literal.getType().resolveBinding().getErasure().getBinaryName());
    }

    /** Takes every palette step {@code name} that {@code which} accepts off its chain. */
    private Optional<String> removeSteps(StepName name, Predicate<MethodInvocation> which, String what, Member of) {
        List<Step> found = paletteSteps(name).stream().filter(s -> which.test(s.step())).toList();
        found.forEach(s -> removeStep(s.source(), s.step()));
        return found.isEmpty() ? Optional.empty() : Optional.of("removed the " + what + " " + shownOf(of)
                + " from " + relative(found.getFirst().source().file));
    }

    /** {@code step} taken off its chain: what it was called on stands in its place. */
    private void removeStep(Source source, MethodInvocation step) {
        source.rewrite.replace(step, source.rewrite.createMoveTarget(step.getExpression()), null);
        removed.add(step);
        source.changed = true;
    }

    /** A new palette step {@code name} on the palette's chain, its arguments built by {@code arguments}. */
    private String appendPalette(String owner, StepName name, String shown,
                                 BiConsumer<Source, List<Expression>> arguments) {
        Palette palette = palette(owner, name.id());
        Source source = palette.source();
        MethodInvocation step = source.ast().newMethodInvocation();
        step.setName(source.ast().newSimpleName(name.id()));
        List<Expression> built = new ArrayList<>();
        arguments.accept(source, built);
        step.arguments().addAll(built);
        appendStep(source, palette.chain(), step);
        return name.id() + "(" + shown + ") in " + palette.where();
    }

    /**
     * {@code member} by reference, cast to its {@code Ref}: a step taking a bare {@code Ref} (no functional interface)
     * always needs the cast, and {@code fills}' {@code Ref.Of0} only when the name is overloaded.
     */
    private Expression typedReference(Source source, LibraryMember member) {
        return cast(source, member, reference(source, member));
    }

    private Expression inferredReference(Source source, LibraryMember member) {
        Expression reference = reference(source, member);
        typable(member);
        if (receiverClash(libraryType(member.id().owner()), member)) {
            throw new IllegalStateException(shown(member.id()) + " has a static and an instance form of one arity, "
                    + "which no reference names: write it by writtenAsMember(Ref.member(…))");
        }
        // A generic method's own type variables are inferred from the target, which a bare reference to a generic
        // step (writtenAs(Ref.Of2<A, B, R>)) does not give: javac would take Object for each. A varargs method
        // matches the step at every arity (Ref.Of9 and Ref.Of10 alike).
        return member.generic() || member.varargs() || overloaded(libraryType(member.id().owner()), member)
                ? cast(source, member, reference) : reference;
    }

    private Optional<String> hide(GlueEdit.Hide hide) {
        LibraryMember member = libraryMember(hide.member());
        if (model.glue().hidden().contains(hide.member().owner() + "#" + hide.member().name())) {
            return Optional.empty();
        }
        // PaletteSteps refuses a hidden name that is labelled too, when the plugin is declared: no build would say so.
        if (paletteSteps(StepName.LABEL).stream().anyMatch(s -> sameName(hide.member()).test(s.step()))) {
            throw new IllegalStateException(shownOf(hide.member()) + " is labelled: take its label off in "
                    + "the palette before hiding it");
        }
        return Optional.of(appendPalette(hide.member().owner(), StepName.HIDDEN, shownOf(hide.member()),
                (source, args) -> {
            args.add(typedReference(source, member));
            if (!hide.why().isEmpty()) {
                args.add(literal(source.ast(), hide.why()));
            }
        }));
    }

    private Optional<String> label(GlueEdit.Label label) {
        LibraryMember member = libraryMember(label.member());
        if (model.glue().hidden().contains(label.member().owner() + "#" + label.member().name())) {
            throw new IllegalStateException(shownOf(label.member()) + " is hidden: show it before labelling it");
        }
        List<Step> present = paletteSteps(StepName.LABEL).stream().filter(s -> sameName(label.member()).test(s.step()))
                .toList();
        if (!present.isEmpty()) {
            Step step = present.getFirst();
            if (step.step().arguments().size() > 1 && step.step().arguments().get(1) instanceof StringLiteral text
                    && text.getLiteralValue().equals(label.label())) {
                return Optional.empty();
            }
            Source source = step.source();
            source.rewrite.replace((ASTNode) step.step().arguments().get(1), literal(source.ast(), label.label()),
                    null);
            source.changed = true;
            return Optional.of("label of " + shownOf(label.member()) + " \"" + label.label() + "\" in "
                    + relative(source.file));
        }
        return Optional.of(appendPalette(label.member().owner(), StepName.LABEL, shownOf(label.member()),
                (source, args) -> {
            args.add(typedReference(source, member));
            args.add(literal(source.ast(), label.label()));
        }));
    }

    private Optional<String> lead(GlueEdit.Lead lead) {
        LibraryMember member = libraryMember(lead.member());
        if (!overloaded(libraryType(lead.member().owner()), member)) {
            throw new IllegalStateException(shownOf(lead.member()) + " has no overload: it leads its name already");
        }
        List<Step> present = paletteSteps(StepName.BY_DEFAULT).stream()
                .filter(s -> sameName(lead.member()).test(s.step()))
                .toList();
        if (present.stream().anyMatch(s -> same(lead.member()).test(s.step()))) {
            return Optional.empty();
        }
        palette(lead.member().owner(), shownOf(lead.member())); // refuses before any step comes off
        present.forEach(s -> removeStep(s.source(), s.step()));
        return Optional.of(appendPalette(lead.member().owner(), StepName.BY_DEFAULT, shownOf(lead.member()),
                (source, args) -> args.add(typedReference(source, member))));
    }

    private Optional<String> entryPoint(Member of) {
        LibraryMember member = libraryMember(of);
        if (paletteSteps(StepName.ENTRY_POINT).stream().anyMatch(s -> sameName(of).test(s.step()))) {
            return Optional.empty();
        }
        return Optional.of(appendPalette(of.owner(), StepName.ENTRY_POINT, shownOf(of),
                (source, args) -> args.add(typedReference(source, member))));
    }

    private Optional<String> fills(GlueEdit.Fills fills) {
        LibraryMember member = libraryMember(fills.factory());
        if (!fills.factory().descriptor().startsWith("()") || member.role() != Role.FACTORY
                && member.role() != Role.STATIC) {
            throw new IllegalStateException(shownOf(fills.factory()) + " is no static method taking nothing: a value"
                    + " the bot fills in is written as one");
        }
        List<Step> present = paletteSteps(StepName.FILLS).stream().filter(s -> same(fills.factory()).test(s.step()))
                .toList();
        if (!present.isEmpty()) {
            Step step = present.getFirst();
            if (step.step().arguments().size() > 1 && step.step().arguments().get(1) instanceof StringLiteral text
                    && text.getLiteralValue().equals(fills.label())) {
                return Optional.empty();
            }
            Source source = step.source();
            source.rewrite.replace((ASTNode) step.step().arguments().get(1), literal(source.ast(), fills.label()),
                    null);
            source.changed = true;
            return Optional.of("fills label of " + shownOf(fills.factory()) + " \"" + fills.label() + "\" in "
                    + relative(source.file));
        }
        return Optional.of(appendPalette(fills.factory().owner(), StepName.FILLS, shownOf(fills.factory()),
                (source, args) -> {
                    args.add(inferredReference(source, member));
                    args.add(literal(source.ast(), fills.label()));
                }));
    }

    private Optional<String> addShape(Member factory) {
        LibraryMember member = libraryMember(factory);
        if (member.role() != Role.FACTORY) {
            throw new IllegalStateException(shownOf(factory) + " is no factory of its type: a shape is written by one");
        }
        boolean present = model.glue().shapes().stream().anyMatch(s -> s.owner().equals(factory.owner())
                && s.name().equals(factory.name()) && s.parameters().equals(factory.parameters()));
        return present ? Optional.empty() : Optional.of(shape(libraryType(factory.owner()), member));
    }

    /**
     * Takes the shape by {@code factory} out: its step, when the declaration keeps another shape; the whole part, when
     * it is a {@code ComponentType.part} with no other (its field and its place in {@code components()}). The only
     * shape of a {@code PluginType} declaration is refused: that is the type itself, removed in its code.
     */
    private Optional<String> removeShape(Member factory) {
        libraryMember(factory);
        Step found = null;
        for (Source source : sources.values()) {
            List<MethodInvocation> steps = new ArrayList<>();
            source.unit.accept(new ASTVisitor() {
                @Override
                public boolean visit(MethodInvocation node) {
                    IMethodBinding method = node.resolveMethodBinding();
                    if (method != null && Glue.shapeStep(method) && same(factory).test(node)) {
                        steps.add(node);
                    }
                    return true;
                }
            });
            if (!steps.isEmpty()) {
                found = new Step(source, steps.getFirst());
                break;
            }
        }
        if (found == null) {
            return Optional.empty();
        }
        Source source = found.source();
        MethodInvocation shape = found.step();
        Expression top = shape;
        while (top.getParent() instanceof MethodInvocation outer && outer.getExpression() == top) {
            top = outer;
        }
        MethodInvocation root = shape;
        while (root.getExpression() instanceof MethodInvocation inner) {
            root = inner;
        }
        if (otherShapes(top, shape)) {
            removeStep(source, shape);
            return Optional.of("removed the shape " + shownOf(factory) + " from " + relative(source.file));
        }
        IMethodBinding rootBinding = root.resolveMethodBinding();
        boolean part = rootBinding != null && root.getName().getIdentifier().equals("part")
                && ComponentType.class.getName().equals(rootBinding.getMethodDeclaration().getDeclaringClass()
                .getErasure().getBinaryName());
        if (!part) {
            throw new IllegalStateException(shownOf(factory) + " is the only shape of its type's declaration in "
                    + relative(source.file) + ": remove the type in its code");
        }
        if (top.getParent() instanceof VariableDeclarationFragment fragment
                && fragment.getParent() instanceof FieldDeclaration field && field.fragments().size() == 1) {
            removeUses(fragment);
            source.rewrite.remove(field, null);
            source.changed = true;
            return Optional.of("removed the part " + fragment.getName().getIdentifier() + " (" + shownOf(factory)
                    + ") from " + relative(source.file));
        }
        if (top.getParent() instanceof MethodInvocation list && list.arguments().contains(top)) {
            source.rewrite.getListRewrite(list, MethodInvocation.ARGUMENTS_PROPERTY).remove(top, null);
            source.changed = true;
            return Optional.of("removed the part by " + shownOf(factory) + " from " + relative(source.file));
        }
        throw new IllegalStateException("the part by " + shownOf(factory) + " in " + relative(source.file)
                + " is neither a field nor an argument: remove it in its code");
    }

    /** Whether the chain ending at {@code top} has a shape step besides {@code shape}. */
    private static boolean otherShapes(Expression top, MethodInvocation shape) {
        for (Expression each = top; each instanceof MethodInvocation step; each = step.getExpression()) {
            IMethodBinding method = step.resolveMethodBinding();
            if (step != shape && method != null && Glue.shapeStep(method)) {
                return true;
            }
        }
        return false;
    }

    /** Takes each argument naming {@code fragment}'s field out of its call, {@code List.of(…)} in every file. */
    private void removeUses(VariableDeclarationFragment fragment) {
        IVariableBinding field = fragment.resolveBinding();
        if (field == null) {
            return;
        }
        for (Source source : sources.values()) {
            source.unit.accept(new ASTVisitor() {
                @Override
                public boolean visit(SimpleName node) {
                    ASTNode use = node.getParent() instanceof QualifiedName qualified
                            && qualified.getName() == node ? qualified : node;
                    if (node != fragment.getName() && field.isEqualTo(node.resolveBinding())
                            && use.getParent() instanceof MethodInvocation call && call.arguments().contains(use)) {
                        source.rewrite.getListRewrite(call, MethodInvocation.ARGUMENTS_PROPERTY).remove(use, null);
                        source.changed = true;
                    }
                    return true;
                }
            });
        }
    }

    private Optional<String> removeFact(Point point) {
        List<Member> calls = point.calls().stream().map(LibraryMember::id).toList();
        for (Source source : sources.values()) {
            MethodInvocation schema = schemaOf(source.unit, point.owner());
            if (schema == null) {
                continue;
            }
            Expression top = schema;
            while (top.getParent() instanceof MethodInvocation outer && outer.getExpression() == top) {
                if (outer.getName().getIdentifier().equals(point.step().id()) && sameCalls(outer.arguments(), calls)) {
                    removeStep(source, outer);
                    return Optional.of("removed " + point.step().id() + " from the schema of "
                            + Point.simpleName(point.owner()) + " in " + relative(source.file));
                }
                top = outer;
            }
        }
        return Optional.empty();
    }

    /** The lines of {@link CheckFile#PATH} this session edits. */
    private static final class Check {
        final Path file;
        final String before;
        final List<String> lines;
        boolean changed;

        Check(Path file, String before) {
            this.file = file;
            this.before = before;
            this.lines = before == null ? new ArrayList<>() : new ArrayList<>(before.lines().toList());
        }
    }

    /** Dismisses {@code member} for {@code reason}, or, when null, takes its dismissals out. */
    private Optional<String> dismiss(Member member, String reason) {
        if (member.isType() ? model.type(member.owner()).isEmpty() : model.type(member.owner())
                .map(t -> t.members().stream().noneMatch(m -> m.id().equals(member))).orElse(true)) {
            throw new IllegalStateException("the library has no " + (member.isType() ? "type " : "member ") + member);
        }
        if (check == null) {
            Path file = model.module().resolve(CheckFile.PATH);
            try {
                check = new Check(file, Files.isRegularFile(file) ? Files.readString(file) : null);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        CheckFile parsed = CheckFile.parse(check.lines);
        List<CheckFile.Line> naming = parsed.lines().stream().filter(l -> l.member().equals(member.toString()))
                .toList();
        if (reason != null && naming.size() == 1 && naming.getFirst().reason().equals(reason)
                || reason == null && naming.isEmpty()) {
            return Optional.empty();
        }
        // Line numbers count from 1; removed from the last so the earlier stay where they are.
        naming.reversed().forEach(l -> check.lines.remove(l.number() - 1));
        if (reason != null) {
            check.lines.add(member + " " + reason);
        }
        check.changed = true;
        return Optional.of((reason == null ? "took the dismissal of " + member + " out of "
                : "dismissed " + member + " in ") + CheckFile.PATH);
    }

    private LibraryType libraryType(String owner) {
        return model.type(owner).orElseThrow(() -> new IllegalStateException("the library has no type " + owner));
    }

    private LibraryMember libraryMember(Member member) {
        return libraryType(member.owner()).members().stream().filter(m -> m.id().equals(member)).findFirst()
                .orElseThrow(() -> new IllegalStateException("the library has no member " + member));
    }

    private static String shownOf(Member member) {
        return member.isType() ? Point.simpleName(member.owner()) : shown(member);
    }

    // --- finding --------------------------------------------------------------------------------------------------

    private static LibraryMember member(LibraryType type, Gap gap) {
        return type.members().stream().filter(m -> m.id().equals(gap.member())).findFirst()
                .orElseThrow(() -> new IllegalStateException("the library has no member " + gap.member()));
    }

    /**
     * Whether another method of {@code member}'s name takes one value fewer or more, the longer one's first being
     * the owner: {@code region(CaptureSource, Rect)} beside {@code region(Rect)}, which {@code Owner::name}
     * matches both ways.
     */
    private static boolean receiverClash(LibraryType type, LibraryMember member) {
        List<ClassDesc> own = MethodTypeDesc.ofDescriptor(member.id().descriptor()).parameterList();
        for (LibraryMember other : type.members()) {
            if (other == member || !other.id().name().equals(member.id().name())) {
                continue;
            }
            List<ClassDesc> theirs = MethodTypeDesc.ofDescriptor(other.id().descriptor()).parameterList();
            List<ClassDesc> longer = own.size() > theirs.size() ? own : theirs;
            if (Math.abs(own.size() - theirs.size()) == 1 && longer.getFirst().isClassOrInterface()
                    && binary(longer.getFirst()).equals(type.name())) {
                return true;
            }
        }
        return false;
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
        step.setName(ast.newSimpleName(point.step().id()));
        for (LibraryMember call : point.calls()) {
            step.arguments().add(cast(source, call, reference(source, call)));
        }
        return step;
    }

    /** Chains {@code step} after {@code top}, after any step this session already chained there. */
    private void appendStep(Source source, Expression top, MethodInvocation step) {
        MethodInvocation chained = chainTops.get(top);
        // A top this session took off its chain is replaced already: the step goes on what it was called on.
        Expression receiver = removed.contains(top) ? ((MethodInvocation) top).getExpression() : top;
        step.setExpression(chained != null ? chained : (Expression) source.rewrite.createMoveTarget(receiver));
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
     * for {@code Greeting.to(String)}, the receiver first for an instance method. A member with a generic signature
     * keeps its type arguments, each of its type variables standing for its bound:
     * {@code Ref.Of2<Params.Of<Object, List<String>>, Input, Do>} for {@code <G> Do pressFirstSaying(Params.Of<G,
     * List<String>>, Input)}, which javac then infers with {@code G} as {@code Object}.
     */
    private Type refType(Source source, LibraryMember member) {
        AST ast = source.ast();
        MethodTypeDesc descriptor = MethodTypeDesc.ofDescriptor(member.id().descriptor());
        MethodSignature signature = member.signature().isEmpty() ? null
                : MethodSignature.parseFrom(member.signature());
        List<Type> arguments = new ArrayList<>();
        if (member.role() != Role.FACTORY && member.role() != Role.STATIC) {
            arguments.add(ast.newSimpleType(name(source, member.id().owner())));
        }
        if (signature != null && signature.arguments().size() == descriptor.parameterCount()) {
            for (Signature parameter : signature.arguments()) {
                arguments.add(type(source, parameter, signature.typeParameters(), true));
            }
        } else {
            for (ClassDesc parameter : descriptor.parameterList()) {
                arguments.add(type(source, parameter, true));
            }
        }
        boolean isVoid = descriptor.returnType().descriptorString().equals("V");
        int count = arguments.size();
        typable(member);
        if (!isVoid) {
            arguments.add(signature != null ? type(source, signature.result(), signature.typeParameters(), true)
                    : type(source, descriptor.returnType(), true));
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

    /**
     * Refuses a member no {@code Ref} interface can name: one declaring a checked exception ({@code Ref}'s
     * {@code call} declares none), or over ten values, or over four for a {@code void}.
     */
    private static void typable(LibraryMember member) {
        if (!member.throwing().isEmpty()) {
            throw new IllegalStateException(shown(member.id()) + " throws " + member.throwing()
                    + ", which no Ref can name: dismiss the gap, or let the library wrap the exception");
        }
        MethodTypeDesc descriptor = MethodTypeDesc.ofDescriptor(member.id().descriptor());
        int count = descriptor.parameterCount()
                + (member.role() != Role.FACTORY && member.role() != Role.STATIC ? 1 : 0);
        boolean isVoid = descriptor.returnType().descriptorString().equals("V");
        if (count > (isVoid ? 4 : 10)) {
            throw new IllegalStateException(shown(member.id()) + " takes " + count + " values: no Ref interface"
                    + " has as many");
        }
    }

    /**
     * {@code signature} as a type of {@code source}, its type arguments and wildcards kept; a type variable of the
     * method ({@code variables}) is written as the erasure of its first bound, any other (the class's) as
     * {@code Object}.
     */
    private Type type(Source source, Signature signature, List<Signature.TypeParam> variables, boolean boxed) {
        AST ast = source.ast();
        return switch (signature) {
            case Signature.BaseTypeSig base -> type(source, ClassDesc.ofDescriptor(String.valueOf(base.baseType())),
                    boxed);
            case Signature.ArrayTypeSig array -> {
                int dimensions = 0;
                Signature element = array;
                while (element instanceof Signature.ArrayTypeSig nested) {
                    element = nested.componentSignature();
                    dimensions++;
                }
                yield ast.newArrayType(type(source, element, variables, false), dimensions);
            }
            case Signature.TypeVarSig variable -> bound(source, variable.identifier(), variables, 0);
            case Signature.ClassTypeSig named -> {
                Type raw = ast.newSimpleType(name(source, binary(named.classDesc())));
                if (named.typeArgs().isEmpty()) {
                    yield raw;
                }
                ParameterizedType typed = ast.newParameterizedType(raw);
                for (Signature.TypeArg argument : named.typeArgs()) {
                    typed.typeArguments().add(typeArgument(source, argument, variables));
                }
                yield typed;
            }
        };
    }

    private Type typeArgument(Source source, Signature.TypeArg argument, List<Signature.TypeParam> variables) {
        AST ast = source.ast();
        return switch (argument) {
            case Signature.TypeArg.Unbounded _ -> ast.newWildcardType();
            case Signature.TypeArg.Bounded bounded -> {
                Type bound = type(source, bounded.boundType(), variables, false);
                if (bounded.wildcardIndicator() == Signature.TypeArg.Bounded.WildcardIndicator.NONE) {
                    yield bound;
                }
                WildcardType wildcard = ast.newWildcardType();
                wildcard.setBound(bound,
                        bounded.wildcardIndicator() == Signature.TypeArg.Bounded.WildcardIndicator.EXTENDS);
                yield wildcard;
            }
        };
    }

    /** The erasure of the type variable {@code identifier}'s first bound, {@code Object} when it is not the method's. */
    private Type bound(Source source, String identifier, List<Signature.TypeParam> variables, int depth) {
        Signature.TypeParam variable = variables.stream().filter(v -> v.identifier().equals(identifier))
                .findFirst().orElse(null);
        Signature first = variable == null ? null : variable.classBound()
                .map(Signature.class::cast)
                .or(() -> variable.interfaceBounds().stream().findFirst().map(Signature.class::cast))
                .orElse(null);
        return switch (first) {
            case Signature.ClassTypeSig named -> source.ast().newSimpleType(name(source, binary(named.classDesc())));
            case Signature.TypeVarSig other when depth < variables.size() ->
                    bound(source, other.identifier(), variables, depth + 1);
            case null, default -> source.ast().newSimpleType(name(source, Object.class.getName()));
        };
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
        return ast.newSimpleType(name(source, binary(desc)));
    }

    /** {@code Lcom/x/Params$Of;} as {@code com.x.Params$Of}. */
    private static String binary(ClassDesc desc) {
        String descriptor = desc.descriptorString();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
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
