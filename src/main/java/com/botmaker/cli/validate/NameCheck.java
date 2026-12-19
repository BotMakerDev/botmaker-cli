// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli.validate;

import com.botmaker.cli.project.Poms;

/**
 * {@link Check#NAME} (2026-12-19, plan {@code 2026-12-19-sdk-split.md} phase 6): a plugin's artifactId ends in
 * {@value #SUFFIX}. The standard every plugin follows is a library {@code <name>} and its plugin
 * {@code <name>-plugin}, two modules of one repository, so a reader of a coordinate always knows which half it is.
 * A plugin that renames itself to follow it keeps its bots by {@code botmaker.plugin.formerly}.
 */
public final class NameCheck {

    /** What every plugin's artifactId ends in; {@code plugin check} finds the library by it. */
    public static final String SUFFIX = "-plugin";

    private NameCheck() {}

    static CheckResult run(PluginSubject subject) {
        if (subject.pom() == null) return CheckResult.skip(Check.NAME, "no pom.xml to read");
        String artifactId;
        try {
            artifactId = Poms.coordinate(subject.pom()).artifactId();
        } catch (Exception e) {
            return CheckResult.fail(Check.NAME, "cannot read " + subject.pom() + ": " + e.getMessage());
        }
        if (artifactId.endsWith(SUFFIX) && artifactId.length() > SUFFIX.length()) {
            return CheckResult.pass(Check.NAME, artifactId);
        }
        String base = artifactId.endsWith(SUFFIX) || artifactId.isEmpty() ? "<name>" : artifactId;
        return CheckResult.fail(Check.NAME, "the artifactId '" + artifactId + "' does not end in " + SUFFIX
                + "; name the plugin's module " + base + SUFFIX + " (and its library, if it has one, " + base
                + "), and set botmaker.plugin.formerly to the coordinate it had so bots follow the rename");
    }
}
