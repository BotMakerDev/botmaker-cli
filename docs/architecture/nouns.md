# Two nouns, and the duplication under `bot` is deliberate

> **2026-10-23: no templates, no gallery.** `bot new --from` clones a published bot linked to its author (remote
> `original`, `upstream` since 2026-10-25; nothing renamed). `GalleryEntry`, `--template` and the gallery pull request below are history.
> **Later that day, the catalog:** `bot publish` and `plugin publish` open an entry pull request on
> `botmaker-catalog` (`CatalogPr`), `bot`/`plugin unpublish` a removal, `bot`/`plugin list` read `catalog.json`;
> no topic is written.

**`plugin` and `bot`, each with its own verbs (2026-09-05).** The four plugin verbs were the top level until
then — `botmaker new`, `validate`, `run`, `publish` — and meant *plugin* while saying so nowhere, because
the bot half already had to spell its noun. The most-typed verb in the program belonged to one of the two
things a person creates here and `--help` was the only place that fact appeared.

It was taken as a **break**, not as aliases: v0.x, an install base days old, and a permanent second spelling
of every verb is worse to carry than one rename. Until 2026-11-30 `MovedCommand` held the four old paths (and
`release`) as *hidden* aliases of one command that ran nothing, printed where the verb went and exited 2; it was
deleted then, so they fail as picocli's `Unmatched argument: 'validate'`.

**`plugin migrate` (2026-12-16) is `validate`'s two migration checks turned into work.** `validate` judges what a
release owes its bots (`migrations`, `removals`); `migrate` lists the same elements whole (`validate.Owed`) and, on a
terminal, settles each open one: a rule's signature written into the plugin's `Migrations` class, `@Migrate.Dropped`,
or a member removed too early put back from the last release's sources jar, compiled and undone when it breaks the
build (`migrate.MigrationEdits`). It came first as a command, the user's call, because a plugin's author works in an
IDE and a rule's body is Java; a window over the same list may follow. The list and the edits print nothing, so that
window could use them.

`doctor` is the other new verb and belongs to neither noun. It reports Java, Maven (through
`Mvn.executable`, so it names the Maven the other verbs will actually run), `gh`, `gh auth`,
`$BOTMAKER_STUDIO` and the projects root. Nothing in it is a new capability — every verb already reports its
own missing tool, *at the moment it is needed*, which is halfway through the first real use. It reaches no
network, and only a missing **required** tool is exit 1.

`botmaker bot new` and `botmaker plugin new` remain different commands about different things that share an
English word, which is why both spell their noun.

`project/BlankProject` re-writes Studio's `MavenService.blankPomXml` + `StarterSources`, and
`gallery/Templates` re-writes its `TemplateProject`; `gallery/GalleryEntry` mirrors
`studio/sharing/GalleryEntry` the way `registry/RegistryEntry` mirrors the registry's. **`botmaker-studio` is
an application, not a library** — depending on it to share forty lines would put JavaFX, OpenCV and JNA
behind a command whose whole promise is a single jar. The precedent and the standing argument are
`validate/StubContexts`'s. What the copies must agree on is *files*, not code: the pom shape (which nothing
maintains after the first commit), and `bots/<owner>-<repo>.json`, which Studio reads.

**`bot publish` never writes `launchTargets`, but this copy of the entry carries it.** Studio reads its absence
as *the author never said*, and the honest declaration from a command that has run no launcher is silence.
The field was missing from the record entirely until 2026-09-16. Then `GalleryCatalog` started regenerating
the gallery's files from these records, and a copy that dropped the field would have deleted Studio's
declaration from every index it wrote.

**The blank names no plugin**, which is the platform rule reaching project creation: the SDK is one plugin
among any number, so a starting point naming it has chosen for the person starting. The repositories stay so
Manage Plugins can add one without hand-edited XML.

**`bot publish` follows the same rule as `publish`** — the release archive is downloaded before an entry
points at it. A gallery entry with no release behind it is a 404 on somebody else's machine, days later.
