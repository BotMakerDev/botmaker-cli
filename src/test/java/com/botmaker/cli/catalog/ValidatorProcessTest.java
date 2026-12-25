// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.catalog;

import com.botmaker.cli.validate.PluginSubject;
import com.botmaker.cli.validate.PluginValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The catalog's plugin checks in their own process: what the plugin does to that process never passes for an answer. */
class ValidatorProcessTest {

    private static final String PATH = "plugins/somedev__thing.json";

    @TempDir
    Path dir;

    @Test
    void a_plugin_gets_the_results_it_gets_in_this_process() throws Exception {
        PluginSubject subject = plugin("System.out.println(\"loading é\");");
        assertEquals(PluginValidator.validate(subject), ValidatorProcess.validate(subject, ValidatorProcess.LIMIT));
    }

    @Test
    void a_plugin_that_ends_its_process_is_refused() throws IOException {
        List<Finding> findings = PluginChecks.judged(PATH, plugin("System.exit(0);"), ValidatorProcess.LIMIT);
        assertTrue(Finding.refused(findings), findings.toString());
        assertTrue(findings.getFirst().message().contains("the plugin ended it, which it must not"), findings.toString());
    }

    @Test
    void a_plugin_that_never_returns_is_refused_at_the_limit() throws IOException {
        List<Finding> findings = PluginChecks.judged(PATH, plugin("while (true) Thread.onSpinWait();"),
                Duration.ofSeconds(5));
        assertTrue(Finding.refused(findings), findings.toString());
        assertTrue(findings.getFirst().message().contains("still running after 5 seconds"), findings.toString());
    }

    /** A plugin that offers nothing and runs {@code statement} when it is constructed. */
    private PluginSubject plugin(String statement) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assumeTrue(javac != null, "no javac in this JRE");
        Path source = Files.createDirectories(dir.resolve("src/p")).resolve("ThingPlugin.java");
        Files.writeString(source, """
                package p;
                import com.botmaker.plugin.api.DeclaredPlugin;
                import com.botmaker.plugin.api.StudioPlugin;
                public final class ThingPlugin extends DeclaredPlugin {
                    public ThingPlugin() {
                        super(StudioPlugin.declare());
                        %s
                    }
                }
                """.formatted(statement));
        Path classes = Files.createDirectories(dir.resolve("classes"));
        assertEquals(0, javac.run(null, null, null, "-encoding", "UTF-8", "-cp",
                System.getProperty("java.class.path"), "-d", classes.toString(), source.toString()));
        Path pom = Files.createDirectories(classes.resolve("META-INF/maven/com.example/thing")).resolve("pom.xml");
        Files.writeString(pom, "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0"
                + "</modelVersion><groupId>com.example</groupId><artifactId>thing</artifactId><version>0.1.0"
                + "</version><name>Thing</name><properties><botmaker.plugin>p.ThingPlugin</botmaker.plugin>"
                + "</properties></project>");
        return PluginSubject.local(List.of(classes), null);
    }
}
