// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.publish.Checks;
import com.botmaker.cli.publish.Listener;
import com.botmaker.cli.publish.PublishTarget;
import com.botmaker.cli.validate.CheckResult;
import com.botmaker.cli.validate.PluginSubject;
import com.botmaker.cli.validate.PluginValidator;

import java.io.IOException;
import java.util.List;

/**
 * A plugin's publish checks, {@code plugin validate}'s: on its folder, built first, and on its published jar as Maven
 * resolves it. The cli's {@code plugin publish} and Studio's Publish of a plugin project (plan
 * {@code 2026-12-19-plugin-project.md} phase 9) run these same checks, so the check that refuses the pull request is
 * the check that refused to open it.
 */
public final class PluginChecks implements Checks {

    private final Subjects subjects;

    PluginChecks(Subjects subjects) {
        this.subjects = subjects;
    }

    /** The checks over Maven on this computer, their progress unsaid. */
    public static PluginChecks onThisComputer() {
        Console console = new Console(true);
        return new PluginChecks(new Subjects(console, new Mvn(console)));
    }

    @Override
    public Result folder(PublishTarget target, Listener listener) {
        try (subjects) {
            return validated(subjects.fromDirectory(target.dir(), true), listener,
                    "the plugin does not pass its own checks (above).");
        } catch (IOException e) {
            return Result.refused(e.getMessage());
        }
    }

    @Override
    public Result published(String coordinate, Listener listener) {
        try (subjects) {
            return validated(subjects.fromCoordinate(coordinate), listener,
                    "the published jar does not pass the plugin's checks (above).");
        } catch (IOException e) {
            return Result.refused("nobody can download " + coordinate + ": " + e.getMessage());
        }
    }

    private static Result validated(PluginSubject subject, Listener listener, String failure) {
        List<CheckResult> results = PluginValidator.validate(subject);
        listener.checks(results);
        return PluginValidator.passed(results) ? Result.passed() : Result.refused(failure);
    }
}
