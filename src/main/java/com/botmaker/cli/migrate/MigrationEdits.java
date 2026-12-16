// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.migrate;

import com.botmaker.cli.validate.Owed;
import com.botmaker.java.grammar.SourceFormatter;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.plugin.api.meta.Migrate;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.BodyDeclaration;
import org.eclipse.jdt.core.dom.ChildListPropertyDescriptor;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.EnumConstantDeclaration;
import org.eclipse.jdt.core.dom.EnumDeclaration;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.Javadoc;
import org.eclipse.jdt.core.dom.MemberValuePair;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.NormalAnnotation;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SingleMemberAnnotation;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/**
 * The three ways {@code botmaker plugin migrate} settles an element {@link Owed} lists as open (2026-12-16): its rule's
 * skeleton written into the plugin's {@code Migrations} class, {@link Migrate.Dropped} put on it, or a member removed
 * too early put back from the last release's sources. Each edits the plugin's sources through JDT trees; none prints.
 */
public final class MigrationEdits {

    private static final String MIGRATE = Migrate.class.getName();
    private static final String MIGRATIONS = "Migrations";

    /**
     * What a restore did.
     *
     * @param file the source changed, or that would have been
     * @param kept whether the change stays: the plugin compiled with it
     * @param why  when not kept, why
     */
    public record Restored(Path file, boolean kept, String why) {}

    private MigrationEdits() {}

    /**
     * Adds {@code item}'s rule, its body left for the author, to the plugin's {@code Migrations} class: the one beside
     * {@code pluginClass}, else the first of that name in {@code root}, else a new one beside {@code pluginClass}.
     *
     * @param root the plugin's source root ({@code src/main/java})
     * @return the file the rule went into
     */
    public static Path writeRule(Path root, String pluginClass, Owed.Item item) throws IOException {
        if (item.rule() == null) {
            throw new IOException(item.display() + " has no declaration in the sources to write a rule for");
        }
        if (pluginClass == null) throw new IOException("the build is not one plugin: no class to put Migrations beside");
        Path file = migrations(root, pluginClass);
        if (!Files.exists(file)) Files.writeString(file, newMigrations(packageOf(pluginClass)));
        String text = Files.readString(file);
        CompilationUnit unit = SourceParser.parse(JavaLevel.LATEST, text);
        AbstractTypeDeclaration type = Declarations.type(unit, MIGRATIONS).orElse(null);
        if (type == null) throw new IOException(file + " declares no class " + MIGRATIONS);

        AST ast = unit.getAST();
        MethodDeclaration rule = JavaLevel.copy(ast, item.rule().method());
        List<String> params = Declarations.params(rule);
        if (taken(type, rule.getName().getIdentifier(), params)) {
            // A type's or constructor's rule is named by its value and kind, never its name: another name serves.
            if (item.kind() != Migrate.Kind.TYPE && item.kind() != Migrate.Kind.CONSTRUCTOR) {
                throw new IOException(file + " already has a rule " + rule.getName() + "(" + String.join(", ", params)
                        + "): write the one for " + item.display() + " in a class of its own");
            }
            String base = rule.getName().getIdentifier();
            int n = 2;
            while (taken(type, base + n, params)) n++;
            rule.setName(ast.newSimpleName(base + n));
        }
        ASTRewrite rewrite = ASTRewrite.create(ast);
        rewrite.getListRewrite(type, type.getBodyDeclarationsProperty()).insertLast(rule, null);
        imports(unit, rewrite, item.rule().imports());
        Files.writeString(file, apply(text, rewrite));
        return file;
    }

    /**
     * Marks {@code item} {@code @Migrate.Dropped(why)}: nothing replaces it.
     *
     * @return the file changed
     */
    public static Path drop(Path root, Owed.Item item, String why) throws IOException {
        if (item.gone()) throw new IOException(item.display() + " is gone: put it back before dropping it");
        Path file = root.resolve(item.file() != null ? item.file() : Declarations.file(item.owner()));
        String text = Files.readString(file);
        CompilationUnit unit = SourceParser.parse(JavaLevel.LATEST, text);
        BodyDeclaration declaration = Declarations.find(unit, item.owner(), item.kind(), item.name(), item.params())
                .orElseThrow(() -> new IOException("no declaration of " + item.display() + " in " + file));
        AST ast = unit.getAST();
        ASTRewrite rewrite = ASTRewrite.create(ast);
        SingleMemberAnnotation mark = ast.newSingleMemberAnnotation();
        mark.setTypeName(ast.newName(new String[] {Migrate.class.getSimpleName(),
                Migrate.Dropped.class.getSimpleName()}));
        StringLiteral reason = ast.newStringLiteral();
        reason.setLiteralValue(why);
        mark.setValue(reason);
        ListRewrite modifiers = rewrite.getListRewrite(declaration, declaration.getModifiersProperty());
        int after = 0;
        List<?> present = declaration.modifiers();
        for (int i = 0; i < present.size(); i++) if (present.get(i) instanceof Annotation) after = i + 1;
        modifiers.insertAt(mark, after, null);
        imports(unit, rewrite, Set.of(MIGRATE));
        Files.writeString(file, apply(text, rewrite));
        return file;
    }

    /**
     * Puts {@code item}, a member gone while its type stays, back as the last release declared it, deprecated for
     * removal, then asks {@code compiles}; the file is put back as it was when that says no.
     *
     * @param last the last release's sources, by entry name
     */
    public static Restored restore(Path root, Owed.Item item, Map<String, String> last, BooleanSupplier compiles)
            throws IOException {
        if (!item.restorable()) throw new IOException(item.display() + " cannot be put back: a whole type is named,"
                + " never restored, and a member only while its type stays");
        String entry = Declarations.file(item.owner());
        Path file = root.resolve(entry);
        String old = last.get(entry);
        if (old == null) return new Restored(file, false, "the last release's sources have no " + entry);
        CompilationUnit before = SourceParser.parse(JavaLevel.LATEST, old);
        BodyDeclaration declared = Declarations.find(before, item.owner(), item.kind(), item.name(), item.params())
                .orElse(null);
        if (declared == null) return new Restored(file, false, "no declaration of " + item.display() + " in the last"
                + " release's " + entry);
        String text = Files.readString(file);
        CompilationUnit unit = SourceParser.parse(JavaLevel.LATEST, text);
        AbstractTypeDeclaration type = Declarations.type(unit, item.owner()).orElse(null);
        if (type == null) return new Restored(file, false, "no type " + item.owner() + " in " + file);

        AST ast = unit.getAST();
        BodyDeclaration copy = JavaLevel.copy(ast, declared);
        if (copy instanceof FieldDeclaration field) {
            // One field of several declared together: only it comes back.
            field.fragments().removeIf(each -> !((VariableDeclarationFragment) each).getName().getIdentifier()
                    .equals(item.name()));
        }
        deprecate(ast, copy);
        ASTRewrite rewrite = ASTRewrite.create(ast);
        ChildListPropertyDescriptor into = copy instanceof EnumConstantDeclaration && type instanceof EnumDeclaration
                ? EnumDeclaration.ENUM_CONSTANTS_PROPERTY : type.getBodyDeclarationsProperty();
        rewrite.getListRewrite(type, into).insertLast(copy, null);
        imports(unit, rewrite, needed(before, declared));
        Files.writeString(file, apply(text, rewrite));
        if (compiles.getAsBoolean()) return new Restored(file, true, "");
        Files.writeString(file, text);
        return new Restored(file, false, "the plugin does not compile with it: " + file + " is as it was");
    }

    // ---------------------------------------------------------------------------------------------

    /** Whether {@code type} declares a method {@code name} with those parameters' simple types. */
    private static boolean taken(AbstractTypeDeclaration type, String name, List<String> params) {
        for (Object each : type.bodyDeclarations()) {
            if (each instanceof MethodDeclaration method && method.getName().getIdentifier().equals(name)
                    && Declarations.params(method).equals(params)) {
                return true;
            }
        }
        return false;
    }

    /** Where the plugin's {@code Migrations} class is, or goes. */
    private static Path migrations(Path root, String pluginClass) throws IOException {
        String pkg = packageOf(pluginClass);
        Path beside = root.resolve(pkg.isEmpty() ? MIGRATIONS + ".java" : pkg.replace('.', '/') + "/" + MIGRATIONS
                + ".java");
        if (Files.exists(beside)) return beside;
        try (Stream<Path> files = Files.walk(root)) {
            Optional<Path> any = files.filter(f -> f.getFileName().toString().equals(MIGRATIONS + ".java")).sorted()
                    .findFirst();
            if (any.isPresent()) return any.get();
        }
        Files.createDirectories(beside.getParent());
        return beside;
    }

    /** A new {@code final class Migrations { private Migrations() {} }} in {@code pkg}, built as a tree. */
    private static String newMigrations(String pkg) {
        AST ast = AST.newAST(AST.getJLSLatest(), false);
        CompilationUnit unit = ast.newCompilationUnit();
        if (!pkg.isEmpty()) {
            PackageDeclaration declaration = ast.newPackageDeclaration();
            declaration.setName(ast.newName(pkg));
            unit.setPackage(declaration);
        }
        TypeDeclaration type = ast.newTypeDeclaration();
        type.setName(ast.newSimpleName(MIGRATIONS));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        MethodDeclaration hidden = ast.newMethodDeclaration();
        hidden.setConstructor(true);
        hidden.setName(ast.newSimpleName(MIGRATIONS));
        hidden.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PRIVATE_KEYWORD));
        hidden.setBody(ast.newBlock());
        type.bodyDeclarations().add(hidden);
        unit.types().add(type);
        return SourceFormatter.format(JavaLevel.LATEST, unit.toString());
    }

    /** Puts {@code @Deprecated(forRemoval = true)} on {@code declaration} in place of any {@code @Deprecated} it has. */
    private static void deprecate(AST ast, BodyDeclaration declaration) {
        declaration.modifiers().removeIf(each -> each instanceof Annotation mark
                && List.of("Deprecated", "java.lang.Deprecated").contains(mark.getTypeName().getFullyQualifiedName()));
        NormalAnnotation mark = ast.newNormalAnnotation();
        mark.setTypeName(ast.newSimpleName("Deprecated"));
        MemberValuePair pair = ast.newMemberValuePair();
        pair.setName(ast.newSimpleName("forRemoval"));
        pair.setValue(ast.newBooleanLiteral(true));
        mark.values().add(pair);
        declaration.modifiers().addFirst(mark);
    }

    /** The upper-case first names {@code node} writes: the types and annotations it may need imported. */
    private static Set<String> typeNames(ASTNode node) {
        Set<String> names = new LinkedHashSet<>();
        node.accept(new ASTVisitor() {
            @Override
            public boolean visit(Javadoc doc) {
                // A name a comment links to is no reason to import it: it may be gone with the rest.
                return false;
            }

            @Override
            public boolean visit(SimpleName name) {
                if (name.getParent() instanceof QualifiedName qualified && qualified.getName() == name) return false;
                if (name.isDeclaration()) return false;
                String id = name.getIdentifier();
                if (Character.isUpperCase(id.charAt(0))) names.add(id);
                return false;
            }
        });
        return names;
    }

    /**
     * The single-type imports of {@code before} that {@code declared} names. Read without bindings: the last release's
     * sources compile against nothing here.
     */
    private static Set<String> needed(CompilationUnit before, ASTNode declared) {
        Set<String> used = typeNames(declared);
        Set<String> out = new LinkedHashSet<>();
        for (Object each : before.imports()) {
            ImportDeclaration declaration = (ImportDeclaration) each;
            if (declaration.isStatic() || declaration.isOnDemand()) continue;
            String name = declaration.getName().getFullyQualifiedName();
            if (used.contains(name.substring(name.lastIndexOf('.') + 1))) out.add(name);
        }
        return out;
    }

    /** Adds each of {@code names} that {@code unit} neither imports nor is in the package of. */
    private static void imports(CompilationUnit unit, ASTRewrite rewrite, Set<String> names) {
        Set<String> present = new LinkedHashSet<>();
        for (Object each : unit.imports()) present.add(((ImportDeclaration) each).getName().getFullyQualifiedName());
        String pkg = packageName(unit);
        ListRewrite list = rewrite.getListRewrite(unit, CompilationUnit.IMPORTS_PROPERTY);
        AST ast = unit.getAST();
        for (String name : names) {
            if (present.contains(name) || !name.contains(".")) continue;
            if (name.substring(0, name.lastIndexOf('.')).equals(pkg)) continue;
            ImportDeclaration declaration = ast.newImportDeclaration();
            Name imported = ast.newName(name);
            declaration.setName(imported);
            list.insertLast(declaration, null);
            present.add(name);
        }
    }

    private static String apply(String text, ASTRewrite rewrite) throws IOException {
        Document document = new Document(text);
        try {
            rewrite.rewriteAST(document, SourceFormatter.rewriteOptions(JavaLevel.LATEST)).apply(document);
        } catch (BadLocationException e) {
            throw new IOException("cannot write the change: " + e.getMessage(), e);
        }
        return document.get();
    }

    private static String packageName(CompilationUnit unit) {
        return unit.getPackage() == null ? "" : unit.getPackage().getName().getFullyQualifiedName();
    }

    private static String packageOf(String binary) {
        int cut = binary.lastIndexOf('.');
        return cut < 0 ? "" : binary.substring(0, cut);
    }
}
