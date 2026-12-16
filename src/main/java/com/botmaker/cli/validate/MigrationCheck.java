// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.cli.validate.PluginApi.Element;
import com.botmaker.cli.validate.PluginApi.Type;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.index.nav.OwnBody;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.plugin.api.meta.Migrate;
import com.botmaker.plugin.host.PluginPoms;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.ArrayType;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.MemberValuePair;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.NormalAnnotation;
import org.eclipse.jdt.core.dom.ParameterizedType;
import org.eclipse.jdt.core.dom.SingleMemberAnnotation;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TypeLiteral;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.AccessFlag;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * {@link Check#MIGRATIONS} (2026-11-01): each element a bot can name of the plugin's own classes marked
 * {@code @Deprecated(forRemoval = true)} has a {@code @Migrate} rule in the plugin's sources, a body of its own that
 * says what replaces it ({@link OwnBody}, 2026-12-16), or says {@link Migrate.Dropped} that nothing does. A
 * {@link Status#FAIL} since 2026-12-16: found only when the next release removes the element, it would be too late.
 *
 * <p>A rule is matched by what its own signature says, read without compiling: the owner's simple name, the
 * element's name and its parameters' simple erased types ({@code @Migrate.Self} left out). That is as much as the
 * sources say without a classpath.
 *
 * <p>The sources are the working copy's {@code src} beside the pom ({@code src/test} left out), else the
 * {@code -sources.jar} beside the plugin's jar; with neither, the check is a skip when anything is deprecated.
 */
final class MigrationCheck {

    /** What a rule names: its kind, the owner's simple name, the element's name and simple parameter types. */
    record Named(Migrate.Kind kind, String owner, String name, List<String> params) {}

    /**
     * What says what replaces an element of one release: its rules, its marks and its elements' own bodies.
     * {@link RemovalCheck} asks the last release's the same question this check asks the build's.
     */
    record Coverage(PluginApi api, Set<Named> rules, List<OwnBody> bodies) {

        /**
         * Whether a rule, {@link Migrate.Dropped} or its own body covers {@code element}, or covers a type deprecated
         * for removal it is in. A rule names its owner by simple name, so two nested types of one name share their
         * rules. A type nothing can make a value of, its constructors hidden and no member of it giving one, is
         * covered when each static member a bot names is: {@code TextButton.of} is all a bot ever wrote of it.
         */
        boolean covered(Element element) {
            if (direct(element)) return true;
            for (Type around : api.around(element)) {
                if (around.forRemoval() && covered(around.element())) return true;
            }
            return element.kind() == Migrate.Kind.TYPE && holder(element);
        }

        private boolean direct(Element element) {
            if (element.dropped()) return true;
            if (rules.contains(named(element))) return true;
            return body(element).filter(OwnBody::serves).isPresent();
        }

        private boolean holder(Element element) {
            Type type = api.type(element.owner()).orElse(null);
            if (type == null || type.is(AccessFlag.INTERFACE)) return false;
            String self = "L" + type.name().replace('.', '/') + ";";
            List<Element> shown = type.members().stream().filter(Element::visible).toList();
            // Only static members and none giving the type: no value of it, made here or elsewhere, has methods to lose.
            if (shown.stream().anyMatch(m -> !m.isStatic() || m.type().equals(self))) return false;
            return !shown.isEmpty() && shown.stream().allMatch(this::direct);
        }

        /** {@code element}'s own body, when its sources mark it for removal. */
        Optional<OwnBody> body(Element element) {
            return bodies.stream().filter(each -> declares(each, element)).findFirst();
        }

        private static Named named(Element element) {
            String owner = PluginApi.simpleName(element.owner());
            return switch (element.kind()) {
                case TYPE -> new Named(Migrate.Kind.TYPE, owner, "", List.of());
                case FIELD -> new Named(Migrate.Kind.FIELD, owner, element.name(), List.of());
                case CONSTRUCTOR -> new Named(Migrate.Kind.CONSTRUCTOR, owner, "", element.params());
                case METHOD -> new Named(Migrate.Kind.METHOD, owner, element.name(), element.params());
            };
        }

        /** Whether {@code body} is {@code element}'s, by its kind, owner, name and erased parameter types. */
        private static boolean declares(OwnBody body, Element element) {
            if (body.kind() != element.kind() || !body.owner().equals(element.owner().replace('$', '.'))) return false;
            List<String> types = body.self() ? body.types().subList(1, body.types().size()) : body.types();
            return switch (element.kind()) {
                case TYPE -> true;
                case FIELD -> body.name().equals(element.name());
                case METHOD -> body.name().equals(element.name()) && types.equals(element.erased());
                case CONSTRUCTOR -> types.equals(element.erased());
            };
        }
    }

    private MigrationCheck() {}

    static CheckResult run(PluginSubject subject) {
        Path own = subject.classpath().getFirst();
        PluginApi api = PluginApi.read(own);
        List<Element> deprecated = api.elements(bot(own)).stream().filter(Element::forRemoval).toList();
        if (deprecated.isEmpty()) return CheckResult.pass(Check.MIGRATIONS, "nothing is deprecated for removal");
        Map<String, String> sources;
        try {
            sources = sources(subject.pom(), own);
        } catch (IOException e) {
            return CheckResult.skip(Check.MIGRATIONS, "cannot read the plugin's sources: " + e.getMessage());
        }
        if (sources == null) {
            return CheckResult.skip(Check.MIGRATIONS, deprecated.size() + " element(s) deprecated for removal, and no"
                    + " sources beside the pom or the jar to read their @Migrate rules from");
        }
        Coverage coverage = coverage(api, sources, own, subject.classpath().subList(1, subject.classpath().size()));
        List<String> open = new ArrayList<>();
        for (Element element : deprecated) {
            if (coverage.covered(element)) continue;
            OwnBody body = coverage.body(element).orElse(null);
            open.add(element.display() + " is deprecated for removal with no @Migrate rule"
                    + (body == null ? ": write one" : ", and its own body cannot stand for one: " + body.problem()
                    + ". Write " + body.skeleton()) + " in the plugin, or mark it @Migrate.Dropped(\"why\") when"
                    + " nothing replaces it. The release after this one may delete it only so");
        }
        if (open.isEmpty()) {
            return CheckResult.pass(Check.MIGRATIONS, deprecated.size() + " element(s) deprecated for removal, each"
                    + " with a rule or a body that is one, or dropped");
        }
        return CheckResult.fail(Check.MIGRATIONS, open);
    }

    /**
     * Which types of {@code own} a bot may name, by its one plugin pom ({@link PluginPoms.PluginPom#nameable}): not
     * the plugin's own half nor an {@code internal} package. With no such pom, only the second.
     */
    static Predicate<String> bot(Path own) {
        List<PluginPoms.PluginPom> poms = PluginPoms.read(own);
        if (poms.size() == 1) return named -> poms.getFirst().nameable("", named);
        return named -> !List.of(named.split("\\.")).contains("internal");
    }

    /** What covers the elements of {@code entry}, read from {@code sources} with {@code rest} as their classpath. */
    static Coverage coverage(PluginApi api, Map<String, String> sources, Path entry, List<Path> rest) {
        Set<Named> rules = new HashSet<>();
        for (String source : sources.values()) rules.addAll(rules(source));
        return new Coverage(api, rules, bodies(entry, sources, rest));
    }

    /** What each element marked for removal says by its own body; none when {@code entry} is not one plugin. */
    private static List<OwnBody> bodies(Path entry, Map<String, String> sources, List<Path> rest) {
        List<PluginPoms.PluginPom> poms = PluginPoms.read(entry);
        if (poms.size() != 1) return List.of();
        List<String> classpath = new ArrayList<>(List.of(entry.toString()));
        rest.forEach(path -> classpath.add(path.toString()));
        return OwnBody.read(sources, classpath, poms.getFirst()::nameable);
    }

    // ---------------------------------------------------------------------------------------------
    // the rules, from the sources
    // ---------------------------------------------------------------------------------------------

    /** Each {@code @Migrate} rule in {@code source}, as its signature names its element. */
    static List<Named> rules(String source) {
        if (!source.contains("Migrate")) return List.of();
        List<Named> found = new ArrayList<>();
        parse(source).accept(new ASTVisitor() {
            @Override
            public boolean visit(MethodDeclaration method) {
                for (Object modifier : method.modifiers()) {
                    if (modifier instanceof Annotation mark && isMigrate(mark.getTypeName())) {
                        Named named = named(method, mark);
                        if (named != null) found.add(named);
                    }
                }
                return false;
            }
        });
        return found;
    }

    private static boolean isMigrate(Name name) {
        String text = name.getFullyQualifiedName();
        return text.equals("Migrate") || text.endsWith(".meta.Migrate");
    }

    private static Named named(MethodDeclaration method, Annotation mark) {
        String owner = null;
        Migrate.Kind kind = Migrate.Kind.METHOD;
        if (mark instanceof SingleMemberAnnotation single) owner = owner(single.getValue());
        if (mark instanceof NormalAnnotation normal) {
            for (Object each : normal.values()) {
                MemberValuePair pair = (MemberValuePair) each;
                Expression value = pair.getValue();
                switch (pair.getName().getIdentifier()) {
                    case "value" -> owner = owner(value);
                    case "name" -> {
                        if (value instanceof StringLiteral literal) owner = simple(literal.getLiteralValue());
                    }
                    case "kind" -> {
                        if (value instanceof Name name) {
                            String last = simple(name.getFullyQualifiedName());
                            for (Migrate.Kind each2 : Migrate.Kind.values()) if (each2.name().equals(last)) kind = each2;
                        }
                    }
                    default -> { }
                }
            }
        }
        if (owner == null) return null;
        List<String> params = new ArrayList<>();
        for (Object each : method.parameters()) {
            SingleVariableDeclaration param = (SingleVariableDeclaration) each;
            if (isSelf(param)) continue;
            String type = simple(param.getType());
            params.add(param.isVarargs() ? type + "[]" : type);
        }
        return switch (kind) {
            case TYPE -> new Named(kind, owner, "", List.of());
            case FIELD -> new Named(kind, owner, method.getName().getIdentifier(), List.of());
            case CONSTRUCTOR -> new Named(kind, owner, "", params);
            case METHOD -> new Named(kind, owner, method.getName().getIdentifier(), params);
        };
    }

    private static boolean isSelf(SingleVariableDeclaration param) {
        for (Object modifier : param.modifiers()) {
            if (modifier instanceof Annotation mark) {
                String text = mark.getTypeName().getFullyQualifiedName();
                if (text.equals("Self") || text.endsWith("Migrate.Self")) return true;
            }
        }
        return false;
    }

    private static String owner(Expression value) {
        return value instanceof TypeLiteral literal ? simple(literal.getType()) : null;
    }

    /** {@code java.util.List<String>} → {@code List}, {@code a.Outer.Inner[]} → {@code Inner[]}. */
    private static String simple(org.eclipse.jdt.core.dom.Type type) {
        return switch (type) {
            case ParameterizedType parameterized -> simple(parameterized.getType());
            case ArrayType array -> simple(array.getElementType()) + "[]".repeat(array.getDimensions());
            default -> simple(type.toString().replaceAll("@\\S+\\s+", "").replaceAll("<.*>", ""));
        };
    }

    private static String simple(String qualified) {
        int cut = Math.max(qualified.lastIndexOf('.'), qualified.lastIndexOf('$'));
        return qualified.substring(cut + 1).strip();
    }

    private static CompilationUnit parse(String source) {
        return SourceParser.parse(JavaLevel.LATEST, source);
    }

    // ---------------------------------------------------------------------------------------------
    // files
    // ---------------------------------------------------------------------------------------------

    /**
     * The text of every {@code .java} file of the plugin, by its path below its source root: under {@code src} beside
     * {@code pom} less {@code src/test}, else in the {@code -sources.jar} beside {@code own}; {@code null} when there
     * is neither.
     */
    static Map<String, String> sources(Path pom, Path own) throws IOException {
        Path src = pom == null || pom.getParent() == null ? null : pom.getParent().resolve("src");
        if (src != null && Files.isDirectory(src)) {
            Path tests = src.resolve("test");
            Path main = src.resolve("main/java");
            Map<String, String> texts = new LinkedHashMap<>();
            try (Stream<Path> files = Files.walk(src)) {
                for (Path file : files.filter(f -> !f.startsWith(tests) && f.toString().endsWith(".java")).toList()) {
                    Path root = file.startsWith(main) ? main : src;
                    texts.put(root.relativize(file).toString().replace('\\', '/'), Files.readString(file));
                }
            }
            return texts;
        }
        String name = own.getFileName().toString();
        if (!name.endsWith(".jar")) return null;
        Path jar = own.resolveSibling(name.substring(0, name.length() - ".jar".length()) + "-sources.jar");
        return Files.isRegularFile(jar) ? jarSources(jar) : null;
    }

    /** The text of every {@code .java} entry of a sources jar, by its entry name. */
    static Map<String, String> jarSources(Path jar) throws IOException {
        Map<String, String> texts = new LinkedHashMap<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            for (JarEntry entry : Collections.list(file.entries())) {
                if (entry.isDirectory() || !entry.getName().endsWith(".java")) continue;
                try (InputStream in = file.getInputStream(entry)) {
                    texts.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return texts;
    }
}
