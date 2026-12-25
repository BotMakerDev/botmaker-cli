// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.cli;

import com.botmaker.cli.catalog.BotChecks;
import com.botmaker.cli.catalog.EntryGate;
import com.botmaker.cli.catalog.EntryPath;
import com.botmaker.cli.catalog.Finding;
import com.botmaker.cli.publish.CatalogPr;
import com.botmaker.cli.publish.Checks;
import com.botmaker.cli.publish.Listener;
import com.botmaker.cli.publish.PublishTarget;

import java.io.IOException;
import java.util.List;

/**
 * A publish's checks on this machine: {@code plugin validate}'s on a plugin's folder and on its published jar
 * ({@link PluginChecks}), the catalog's rules 6–8 on a bot's folder. The validator runs first and a failure stops the
 * publish: the check that refuses the pull request is the check that refused to open it.
 */
final class CliChecks implements Checks {

    private final Main main;
    private final CatalogPr.Reader catalog;
    private final PluginChecks plugin;

    CliChecks(Main main, CatalogPr.Reader catalog) {
        this.main = main;
        this.catalog = catalog;
        this.plugin = new PluginChecks(main.subjects());
    }

    @Override
    public Result folder(PublishTarget target, Listener listener) {
        if (target.kind() == EntryPath.Kind.PLUGIN) return plugin.folder(target, listener);
        try {
            List<Finding> findings = BotChecks.checkFolder(target.dir(), EntryPath.bot(target.repo()),
                    EntryGate.pluginRepos(catalog.catalog().found()), main.mvn());
            List<String> errors = findings.stream().filter(f -> f.severity() == Finding.Severity.ERROR)
                    .map(Finding::message).toList();
            findings.stream().filter(f -> f.severity() != Finding.Severity.ERROR).forEach(f -> listener.warn(f.message()));
            return errors.isEmpty() ? Result.passed() : Result.refused(String.join("\n", errors));
        } catch (IOException e) {
            return Result.refused(e.getMessage());
        }
    }

    @Override
    public Result published(String coordinate, Listener listener) {
        return plugin.published(coordinate, listener);
    }
}
