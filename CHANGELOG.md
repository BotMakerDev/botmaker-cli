# Changelog

All notable changes to `botmaker-cli`.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this module uses
[semantic versioning](https://semver.org/). `release.sh` refuses to cut a version with no section here.

## [Unreleased]

### Added

- `plugin check` knows that a host writes an `Optional` by itself, as it does a list or a map.
- **`botmaker bot run --runs N --wait`**: a run that finds no free account or device waits for one in BotMaker's core,
  and starts by itself once it can. The command ends once the first runs have started.

### Changed

- **A slow start of several runs is waited for.** After five minutes `botmaker bot run` says that the runs are still
  starting, and goes on waiting, instead of failing while they start anyway.
- **`botmaker mcp-bridge` can be told which bot it works on**, by `BOTMAKER_BOT`, the bot's folder. Calls that name no
  project then go to that bot, whichever one Studio shows. An explore crew's workers are started this way.
- Jackson is 2.22.4, the version Studio uses.
- `CoreFeed.At`, `McpBridge.Upstream` and `AiTool.Connection.Http` print without their token.
- A release's packages are built with tools of a fixed version, each checked against its sum.
- The dnf and apt repositories take a release only when it is signed, its rpm included.
- **A catalog entry is tied to its repository's GitHub id.** A new entry carries `repositoryId` and `ownerId`, written
  by `plugin publish` and `bot publish`. When GitHub has another repository at an entry's name, its releases, yanks and
  removals are refused and the index leaves it out, with a line in its report.
- A new entry, or a move, that takes a name another entry had formerly, or holds for another repository, is refused,
  unless an admin opens it.
- A cli from before this version does not read an entry that carries the ids.
- `plugin check` fails when the plugin's library is not among its dependencies, and says so (`noLibrary` in `--json`). A
  plugin meant to have no library says `<botmaker.library>none</botmaker.library>` in its pom; it passes, and the answer
  says nothing is compared.
- `unpublish` accepts an admin of the catalog, as `yank` does.
- `contract-links` covers bot-api too, and fails on a method this contract asks for that the plugin does not supply.
- `core pilot --help` names BotMaker's relay, the way `--transport` takes until another is picked.
- **The catalog's check runs a plugin's checks in a process of its own**, for at most 10 minutes.
- `plugin new` refuses a name that is no repository name, and `bot new` a name or package that Java cannot carry (`2fa`,
  `com.new`).
- Removed, used by nothing: `Checks.LEFT_TO_THE_CATALOG`, `DerivedFacts.read`.
- A publish that is refused says which refusal it is (`Refusal.Why`, on `Publish.Outcome.Refused` too), so a caller
  with words of its own reads no message.
- A glue step's name is a `StepName` in `com.botmaker.cli.engine`, and a catalog change's status a
  `ListingPolicy.Status`; both were plain text.

### Fixed

- `botmaker reports` counts a problem once when an author whose name is in the bot's package reported it too. It counted
  apart from the same problem reported by others.
- Files BotMaker shares with the user or another program (Claude's and Codex's settings, a plugin's sources in
  `plugin fix`) are replaced whole, so an interrupted write leaves the old file. Codex's `config.toml` keeps the comment
  above the table after BotMaker's.
- The catalog's check asks a plugin that is only a dependency for neither its palette nor its editors; its faults
  refused the author's entry. A plugin on the toolkit's retired groupId is held to the same scope rules as one on the current.
- A `@Migrate` rule that names a nested type covers that type alone, not every type of the same simple name.
- The temporary folders of `plugin validate`, the catalog's check and a publish's catalog clone are
  deleted when the work ends.
- A file over 2 MB on GitHub is refused without downloading the rest of it.
- A version whose number is too long to count with (`1.0.99999999999`) is no version; it ended the command.
- `botmaker update` run through a link to a Maven or JBang cache's jar refuses as it does for the jar itself.
- **Studio's update on macOS goes on when the disk image does not unmount**: it is unmounted by force, and a download
  that cannot be deleted no longer reports a finished update as failed.
- The reports of a bot with more than 100 issues miss none when an issue changes while the list is read.
- A bot's first commit leaves `target/` out also when the folder has a `.gitignore` that does not name it.
- A publish that refuses a folder's `origin` names its address without the user part.
- **A publish reads all it needs of the catalog before it commits, tags or releases anything.** An entry or a
  `catalog.json` that is there and cannot be read (written by a later version, or over 2 MB) stops it and says why; it
  counted as not listed. `unpublish`, `yank` and the advisory commands say the same.
- A publish whose tag is on the commit already, while files are still to be written and committed, is refused: the tag
  would have been published without them.
- An open pull request of somebody else's, from a branch of the same name, is no longer given as yours.
- A bot whose `origin` is spelled in another case than its catalog entry updates that entry instead of adding a second.
- **A file GitHub did not serve is no longer taken for a missing one.** The catalog's index keeps a bot's row when a pom
  could not be read, and a publish stops with "could not reach GitHub" instead of treating a listed entry as a new one.
  `unpublish`, `yank` and the advisory commands say the same instead of "not listed, or GitHub did not answer".
- **A command waits for the core as long as the work may take.** Opening a bot and reloading its plugins get 10 minutes,
  since libraries may be downloaded, `bot run --runs` 5, and a plugin's tool (`botmaker tool`) 15. Each was given up
  after 60 seconds, while the core went on with it.
- `mcp-bridge`: a call that breaks after the core was sent it says why, and that it may have been carried out. It was
  answered as "BotMaker's core is not running", which invites a second call.
- **`plugin validate` sees a member that is still there and breaks a bot all the same**: made static, no longer static, or
  public in the last release and protected now. `removals`, `library-removals` and `plugin migrate` say it as a change.
- `plugin validate` no longer refuses a deleted override that a JDK type still declares with the same parameters,
  `toString()` among them.
- `plugin validate` and `plugin migrate` read the last release with its own plugin package. A plugin class moved into the
  API's package hid every removal.
- The rule `library-removals` says to write for a field names its kind, and the receiver of an instance field. Written as
  advised before, it did not pass.
- The catalog's check warns on the pull request about each check that did not run, and asks for a re-run when the last
  release could not be fetched.
- `plugin migrate`, run from a repository whose plugin is one of its modules, writes, drops and restores in that module.
  It looked for the sources beside the repository's own pom and found none.
- **`plugin validate` judges a managed value as BotMaker writes it.** A class declared in several ways is tried on the one
  that writes the first value, and a value may start as its type's `freshCall()` or as a palette's `fills` step. Each was
  refused. An initial given to a type that only a `fills` step declares is refused, since it cannot be written.
- `plugin validate` refuses a managed value with no initial that BotMaker has nothing to start with: an enum, a `String` or
  another type no loaded plugin declares, a `Map.Entry`, or a generic type that is no container. A value of a type with no
  literal in Java, such as `BigDecimal`, is refused with an initial too, unless a plugin declares the type.
- `plugin validate` without JavaFX skips `value-types` and `managed` whenever a plugin's types or managed values need JavaFX
  to load, also when a holder's own error hides it; that one blamed the plugin. Any other class it cannot load is a
  failure now, and was a skip.
- An `assert` that fails in a plugin's palette, types, values or editors is a finding of `plugin validate`. It ended the
  command.

## [0.17.2] — 2026-12-23

### Changed

- Built against botmaker-plugin-host 0.17.1 (was 0.17.0).
- Built against botmaker-plugin-archetype 0.15.2 (was 0.15.1).
- Built against botmaker-java 0.8.0 (was 0.7.0).

## [0.17.1] — 2026-12-22

### Changed

- `botmaker core pilot` names the phone app BotMaker (it was BotPilot).
- Built against botmaker-plugin-archetype 0.15.1 (was 0.15.0).

### Fixed

- `Central` asks a checksum again when the repository answers 429 or 503, up to three times, after the
  `Retry-After` it names (at most 30 s) or 2, 4, 8 s: a `.bmk` export no longer refuses on Central's first throttle.

## [0.17.0] — 2026-12-21

### Fixed

- The bundled plugin template is fetched as `com.github.BotMakerDev.botmaker-plugin-archetype:botmaker-plugin-archetype`
  (classifier `template`), where JitPack serves the two-module archetype's zip; the old coordinate found none for
  v0.15.0.

### Changed

- **Fix the easy ones shapes no factory a host could not write** (2026-12-21, the SDK's CI refused six shapes it
  had written): a factory whose parameters hold a library type the plugin declares nowhere (`Button.of(Finder)`,
  `MapLaws.of(MapForm)`), through containers and type arguments, is refused with the type it holds, as
  `plugin validate`'s value-types check refuses the shape. An enum, a functional interface, a JDK type, the type
  itself and one the same session shaped pass (`LibraryApi.LibraryMember.parts`). A type's other factories are still
  shaped; the refused one stays a gap.
- **Fix the easy ones offers nothing to the palette, and a generic member's glue compiles** (2026-12-20, found
  driving the SDK's plugin window): `GlueEdits.easy` leaves out every not-in-the-palette gap, a choice the author makes
  (offering a type was one answer, now the author's alone). A library method with type variables of its own
  (`<G> Do pressFirstSaying(Params.Of<G, List<String>>, Input)`) is written cast to its `Ref`, typed from its generic
  signature (`LibraryApi.LibraryMember.signature`, read off the class file) with each type variable as its bound's
  erasure: `(Ref.Of2<Params.Of<Object, List<String>>, Input, Do>) Do::pressFirstSaying`. A bare reference left javac
  inferring `Object` for the step's `A, B, R`, so one such fix put every file of *Fix the easy ones* back. A varargs
  member (`Condition.xor(Condition...)`) is cast too, a bare reference matching `writtenAs` at every arity; a member
  declaring a checked exception is no easy fix, its fix refused with why (`Ref`'s `call` declares none). A factory
  named by `Ref.member(Owner.class, "name", …)` counts as written (the SDK's `CaptureSource.region`), and one with a
  static and an instance form of one arity is no easy fix, a bare reference to it being ambiguous. A shape is
  refused before it is written when `writtenAs` could not read its parts back by name (`Area.between(found)` with no
  `found()`, an instance or varargs factory, no `-parameters`): such glue compiled and then failed the plugin's
  class load.

- **A tile names its category, an edit its type** (2026-12-19, plan `2026-12-19-plugin-window-guidance.md` phase 4):
  `PluginView.Shelf` gains `category`, the id `TypeView.category()` names (empty for values and windows), and
  `GlueEdit.type()` gives the binary name of the type an edit is about, so the plugin window filters by a clicked tile
  and sorts by last edited.
- **An edit answers in one line and tells its stages** (2026-12-19, plan `2026-12-19-plugin-window-guidance.md`
  phase 2): `PluginEngine.Answer.summary()` says what the edit did in one line — the first edit written and how many
  more, the first one left, and the gap count when it moved (`Wrote label(Api::greet) — 277 gaps to 276`); a rebuild
  that fails gives `Put every file back: ` and its first `[ERROR]` line only. `lines()` keeps the whole report.
  `edit(dir, edits, stages)` tells each `EditStage` as it begins: reading, writing, building (none when nothing was
  written).
- **A gap has a status** (2026-12-19, plan `2026-12-19-plugin-window-guidance.md` phase 1): `GapStatus` (problem,
  suggestion, choice, fine) from `GapKind.status()` — a shape or a read-back missing is a problem, an overload with no
  `Ref` a suggestion, *not in the palette* a choice, never a fault — and `GapKind.whyItMatters()` says what a bot's
  author meets while it stays open. `PluginView` sorts its types worst status first and gives the plugin window's
  Overview its queue (`next()`: problems, then suggestions, the type a bot reaches most first; choices never) and its
  tiles (`inventory()`: each palette category's offered members, the values, the windows); each `TypeView` says its
  package, whether it is `internal`, its status, its palette category and each member's `PaletteState` (offered,
  hidden, not decided). All are derived from what the view already carries, so its JSON does not change.
- **`AiTool.Work`** (2026-12-19, plan `2026-12-19-plugin-project.md` phase 9): a session on a plugin (`PLUGIN`) keeps
  the tool's own file edits (Claude Code's Edit and Write, Codex's `workspace-write`, Gemini's writing tools,
  opencode's `edit`), only the shell being off unless allowed, and its prompt names `plugin_engine`. `BOT`, the
  default of every existing overload, is unchanged.
- **`PluginChecks`** (2026-12-19, same phase): `plugin publish`'s checks (`plugin validate` on the folder and on the
  published jar) as a public `Checks`, which `CliChecks` and Studio's Publish of a plugin project both run.
- **`PluginView.easy`** (2026-12-19, plan `2026-12-19-plugin-project.md` phase 7): the open gaps whose fix the engine
  writes alone, each after those before it (`GlueEdits.easy`, a dry run whose session is dropped), for the window's
  *Fix the easy ones*.
- **`GlueEdit.Fix` and `GlueEdit.AddFact`** (2026-12-19, plan `2026-12-19-plugin-project.md` phase 6): a window fixes
  one gap (`fix <gap kind> <member>`, nothing written once the gap is gone) and adds a call fact
  (`add-fact <kind> <type> <call>…`) by an edit, like the rest; `PluginView.TypeView` lists the type's library
  members with their roles, and `Point.of(step, owner, calls)` builds a fact from a step's name.

- **`NewPlugin`** (2026-12-19, plan `2026-12-19-plugin-project.md` phase 5): `plugin new <name> --owner <account>`'s
  copy with the command's defaults, for a host with no command line (Studio's *New plugin*); it refuses a name or an
  owner that is not one, and a folder that exists.
- **`plugin validate` judges the palette a plugin's steps declare** (2026-12-19, plan `2026-12-19-plugin-engine.md`
  phase 4): with the contract's palette annotations gone there is no discovered palette; a plugin with no `palette`
  step offers nothing, and its `fills` steps are what `TYPES` checks.
- Built against botmaker-studio-api 0.24.0 (was 0.23.0).
- Built against botmaker-plugin-host 0.17.0 (was 0.16.0).
- Built against botmaker-plugin-archetype 0.15.0 (was 0.14.0).
- Built against botmaker-java 0.7.0 (was 0.6.0).

### Added

- **The plugin window's view** (2026-12-19, plan `2026-12-19-plugin-project.md` phase 4): `engine.PluginView`, the
  model and its open gaps as plain records, by type (its gaps, shapes, refs, call facts, palette steps; gaps first)
  and by `GlueKind` (types, palette, refs, call facts, values, windows), the counts by gap kind, the stale
  dismissals, the read-only steps (values, windows, toolbar, editors) and the build's first error when it fails.
  `Glue.steps` reads each step of the glue with its file and line (`GlueStep`) in the same parse.
  `PluginEngine.view` never throws. A plugin with no library of its own (basics-plugin) is read with none
  (`PluginModel.noLibrary`): no gap, its glue still shown, and `plugin check` says so on its first line.
- **The engine's edits that are no gap's fix** (2026-12-19, plan `2026-12-19-plugin-project.md` phase 3): a sealed
  `engine.GlueEdit` (hide, show, label, lead, entry point, fills, offer, drop, add and remove a shape, remove a call
  fact, dismiss and take a dismissal back), written by `GlueEdits.apply` through JDT trees or as a line of
  `check.txt`, each idempotent; `PluginEngine.edit` writes a list and checks again, putting every file back when the
  plugin no longer builds. `plugin fix --edit <kind> <words>…` serves the same. Removing the only shape of a
  `PluginType` declaration is refused: that is the type itself.
- **`PluginEngine`, check and fix as one public front end** (2026-12-19, plan `2026-12-19-plugin-engine.md` phase 9):
  `plugin check`, `plugin fix` and the core's `plugin_engine` tool answer through it, over a model source
  (`Subjects::model` on this computer). The bridge counts `plugin_engine` among the tools that need no bot.
- **`plugin validate` checks the library's moves** (2026-12-19, plan `2026-12-19-plugin-engine.md` phase 8): the new
  check `library-removals` compares the library jar the plugin's last release pinned (read from that release's pom)
  with the one the build pins now, a sibling module's fresh `target/classes` first. A public type or member gone, or a
  method whose parameters changed, needs a `@Migrate` rule in the plugin (`name = "…"` when its type is gone), or the
  pom's `<botmaker.removed>` listing the type gone; otherwise the check fails. A return type alone changed, or a member
  moved to a supertype, is not gone.
- **`botmaker plugin fix`** (2026-12-19, plan `2026-12-19-plugin-engine.md` phase 7): writes the fix of each gap
  `plugin check` lists, or of each `--gap <member>`, through JDT trees: a factory gets a part,
  `ComponentType.part(Owner.class).writtenAs(Owner::factory)`, in the `TypeHolder`'s `components()`; a member named
  nowhere gets a typed `Ref` constant in `LibraryRefs` beside the plugin's class; a type left out of the palette gets an
  `offer` step. `--point <kind> <type> <call>…` writes a fact about a type's calls (`exclusive`, `after`, `implies`,
  `converts`, `cleared-on`) as its `CallSchema` step, once: a second run changes nothing. The plugin is built again
  after; if it no longer compiles, every file is put back.

- **`botmaker plugin check`** (2026-12-19, plan `2026-12-19-plugin-engine.md` phase 6): builds the plugin from its
  repository's aggregator (so the sibling library is read from its sources, not a stale local jar), finds its library
  by the naming standard (`<name>` beside `<name>-plugin`), and prints the engine's gaps grouped by kind, or `--json`
  for an agent. `src/main/botmaker/check.txt` in the plugin module dismisses gaps, `<member> <reason>` per line; a line
  naming no member of the library, or giving no reason, is reported as stale. Exit 1 while a gap or a stale line is
  left.

- **The plugin engine's model** (2026-12-19, plan `2026-12-19-plugin-engine.md` phase 5): `engine.PluginModel` reads
  a plugin module beside its library, the library's public surface by ClassGraph and the module's sources by
  `botmaker-java`'s bound parser, and lists what the glue does not say as typed `Gap`s: a factory with no shape, a
  chain step of an undeclared type no glue reaches, a type a bot builds that no `PluginType` declares, an overload
  named nowhere while its siblings are, a type with static methods the palette neither offers nor hides. A member
  named through a supertype counts. No command serves it yet (`plugin check` is next).

- **A plugin's artifactId ends in `-plugin`** (2026-12-19, the naming standard): `plugin validate` refuses one that
  does not, in a new `name` check, and says to name the module `<name>-plugin` (its library `<name>`) and to set
  `botmaker.plugin.formerly` so bots follow the rename. `botmaker plugin new` writes the standard: a repository pom
  holding the version and two modules, the library `<name>` and the plugin `<name>-plugin`, each at JitPack's module
  coordinate `com.github.<owner>.<repo>:<module>` (`<name>` is the given artifactId less a trailing `-plugin`).

- **A plugin may be one module of its repository** (2026-12-19, plan `2026-12-19-sdk-split.md`): a repository whose
  root pom is not the plugin has it in the one module whose pom sets `botmaker.plugin` (`project.PluginModules`). The
  catalog entry stays `{repo, releases}`: its check, pins, index and publish read that module's pom under the root's
  properties, managed versions and parent, and name it by JitPack's module coordinate,
  `com.github.<owner>.<repo>:<artifactId>`; a plugin row takes its newest release's. `plugin validate` and
  `plugin publish` in the repository's folder build it from the root and check the module. A coordinate of that form
  finds its repository's tags too (`Subjects.repositoryUrl`).

- `botmaker plugin migrate` (2026-12-16) builds the plugin and lists each element deprecated for removal or gone since
  the last release, with how it stands: its own body, a rule, dropped, listed as removed, or open and why. On a terminal
  it offers, for each open one, to write its `@Migrate` rule's signature into the plugin's `Migrations` class (made
  beside the plugin class when missing), to mark it `@Migrate.Dropped`, or to put back a member removed too early from
  the last release's sources jar, deprecated, undone when the plugin no longer compiles. With no terminal, or
  `--list`, it only lists and exits 1 while one is open. The list is `validate.Owed`, the edits
  `migrate.MigrationEdits`; neither prints, and the sources change through JDT trees.

- `botmaker plugin validate` compares the build with the plugin's last release (the newest tag older than the version
  checked) in a new `removals` check, and refuses a release that removes an element that release did not deprecate for
  removal with a `@Migrate` rule, a body that is one, or `@Migrate.Dropped` (2026-12-16). To remove one outright, list
  it in the pom's `<botmaker.removed>` (type names, or `a.b.*` for a package); a listed name that removes nothing is a
  warning. Both jars are read by ClassGraph, never loaded.

### Changed

- **`plugin validate`'s `migrations` check refuses** an element deprecated for removal with no rule, no body that is one
  and no mark; it warned until now (2026-12-16). Only what a bot can name counts: the plugin class's own package and
  `internal` packages are left out. A type no value is ever of is covered by its static members.
- `botmaker plugin validate` no longer asks for a `@Migrate` rule on an element deprecated for removal whose own body
  already says what replaces it (2026-12-16). When the body cannot serve, the warning says why and gives the rule's
  signature to paste.

## [0.16.2] — 2026-12-15

### Fixed

- **A published bot builds on JitPack, so another bot can call its release.** `bot publish` now writes and commits
  `jitpack.yml` and `.jitpack/build.sh` for a bot as it does for a plugin; without them JitPack built a bot on its
  default JDK, failed `release 25`, and linking a bot's release answered "nobody serves". The `.bmk` holds neither.

## [0.16.1] — 2026-12-14

### Fixed

- **The catalog accepts a bot whose `.bmk` packs a jar from Google's Maven.** SDK 1.14.0 brings `apksig`, which only
  Google's Maven serves, so every bot on it was refused ("not the jar JitPack serves, nor one Maven Central
  serves"). A packed jar now passes when JitPack or Google's Maven serves those very bytes (`Central.google()`).

## [0.16.0] — 2026-12-14

### Changed

- `plugin validate`'s stub contexts answer `set(Object)` as the contract now does and serve no `source()`
  (2026-12-14, plan `2026-12-13-plugin-expressions.md` phase 10).
- `plugin validate` judges a declared call by its factory's parts alone (2026-12-12, plan
  `2026-12-11-recorded-chains.md` phase 8): declared links are gone from the contract.

- **`start_studio` starts a Studio Claude can drive** (2026-12-02): `ui` left out keeps a dev Studio's default, the
  `ui` tool served; `ui: false` starts one without it. A Studio already running is "runs already" whatever its ui.
- `plugin validate` refuses a pool for a type the plugin's `types()` do not declare (2026-11-30, spec
  `2026-11-30-linked-parameters-design.md`).
- Built against botmaker-studio-api 0.23.0 (was 0.22.0).
- Built against botmaker-plugin-host 0.16.0 (was 0.15.0).
- Built against botmaker-plugin-archetype 0.14.0 (was 0.13.0).
- Built against botmaker-java 0.6.0 (was 0.5.0).

### Removed

- `MovedCommand`: `botmaker new|validate|run|publish|release` no longer print where they went; picocli answers
  `Unmatched argument` (2026-11-30, plan `2026-11-30-core-coexistence.md` phase 7). No caller was left in the
  umbrella's workflows, scripts or `sluice.yml`.

### Added

- `botmaker core close --force` closes a bot an assistant session works on (2026-11-30, plan
  `2026-11-30-core-coexistence.md` phase 1).

### Fixed

- The core the MCP bridge starts runs from a private copy of its class folders and `-SNAPSHOT` jars
  (2026-11-30, plan `2026-11-30-core-coexistence.md` phase 3), so a `mvn install` no longer breaks the running core
  with `NoClassDefFoundError`. The next start takes what is built then.
- `bot run`, `bot run --runs` and `tool` name their bot on every call, so Studio or an assistant working on another
  bot no longer receives their run, their stop or their tool call.
- A command ends its session with the core as it ends, so it no longer holds its bot from the next `core close` or
  `core quit`.
- `mcp-bridge` opens the session's bots again after the core restarted, the one it works on last (phase 2). When that
  one does not open, or the session had closed it, the calls naming no `project` are refused until `open_project` or
  `show_project`, so none of them reaches another bot.
- `mcp-bridge` no longer deadlocks when `start_studio` moves it while a call waits for a core.

## [0.15.0] — 2026-11-30

### Changed

- The params types come from `botmaker-bot-api` (2026-11-29, spec `2026-11-29-bot-contract-design.md`); CI installs
  bot-api before the contract.
- Built against botmaker-studio-api 0.22.0 (was 0.20.0).
- Built against botmaker-plugin-host 0.15.0 (was 0.14.2).
- Built against botmaker-plugin-archetype 0.13.0 (was 0.11.2).
- Built against botmaker-java 0.5.0 (was 0.4.2).

### Added

- `botmaker core pilot [status|start|stop|reset]` (2026-11-27): the core's Remote Pilot from the shell, over
  `POST /pilot` with the bearer. `start --transport tailnet|funnel|quick-tunnel|lan` prints the pairing QR and link
  only to a terminal, never to a pipe. Exit 0 done, 1 refused, 2 no core.

### Fixed

- `start_studio` just after `quit_studio` (2026-11-28, `McpBridge`): Studio's quit answers before Studio has closed,
  so the core still counted its channel and the start answered "Studio runs already" with none left a moment later.
  After a `quit_studio` the bridge passed on, a start waits up to a minute for that Studio to leave, then starts one.
- A thin `mcp-bridge` (2026-11-28, `McpBridge`, `CoreProcess`, the user's call): one MCP session with the core,
  deleted when it is dropped and when the bridge ends, so the core no longer keeps one per restart and pushes to the
  dead; a call the stopped core never received goes to the core found or started next instead of answering that none
  runs; with no core, `tools/list` lists `start_studio` alone, never the last core's tools; and a core that is ending
  is waited out before another is started, which would end at once beside it.
- `plugin validate` no longer checks a set of records (`openSet(id).ofRecords()`, 2026-11-27) as constants of
  `java.lang.Record`: the host declares its records from their components and writes no value of it.

## [0.14.4] — 2026-11-25

### Changed

- The MCP server is named `botmaker`, for the core it serves with or without Studio, not `botmaker-studio`: its
  tools are `mcp__botmaker__*`. Register it again with `botmaker mcp install <tool>`; remove the old entry yourself.

### Fixed

- `start_studio` without `home`, after one with a sandbox `home`, waited three minutes on the sandbox's core, which the
  user's Studio never reaches, and the bridge started a stray core there; it now talks to the user's own core again
  (`McpBridge.coreFor`).

### Added

- The dev Studio that `botmaker studio start`, `botmaker plugin run --umbrella` and `start_studio` start from a checkout
  reloads recompiled classes while it runs: `-Pdevreload`, on a JetBrains Runtime from `$BOTMAKER_JBR` or `~/.jdks/jbr-*`
  (`DevStudio`).

## [0.14.3] — 2026-11-24

### Changed

- Built against botmaker-studio-api 0.20.0 (was 0.19.1).
- Built against botmaker-plugin-host 0.14.2 (was 0.14.1).
- Built against botmaker-plugin-archetype 0.11.2 (was 0.11.1).
- Built against botmaker-java 0.4.2 (was 0.4.1).

## [0.14.2] — 2026-11-24

### Added

- `botmaker studio update [--check]` updates the installed Studio to its latest release, the way it was installed:
  the rpm or deb from its dnf or apt repository (else the release's package), an AppImage replaced in place, the
  MSI run, the `.app` replaced from the dmg. Each download is checked against the release's `checksums_sha256.txt`,
  root is asked by `sudo` at a terminal, else `pkexec`, and it refuses while Studio runs. Studio's *Check for
  Updates* runs the same code (`update.StudioUpdate`).

### Changed

- `botmaker studio dev` starts Studio with the assistant's `ui` tool on, so Claude can read and press its windows
  without restarting it; `--no-ui` starts it without. The released Studio never serves it.

## [0.14.1] — 2026-11-22

### Added

- `botmaker studio [project]` (2026-11-22) starts the released Studio on its own and returns. Studio's output goes to
  `studio.log` in the cache folder. The command is `--studio`, else `$BOTMAKER_STUDIO`, else the saved one, else the
  package's `/opt/botmaker-studio/bin/BotMaker Studio`. `botmaker studio dev [project]` installs `botmaker-studio`
  and its upstreams from the checkout (`-am install`, no tests), then starts its `javafx:run` the same way, logging
  to `studio-dev.log`. `--no-build` skips the install. `botmaker studio set --umbrella <dir>` and
  `--command <command>` save the checkout and the released command in `studio-places.properties`, in the config
  folder. The checkout may be named by its `botmaker-studio` folder. `--forget-umbrella` and `--forget-command`
  drop a saved value. `plugin run`, `mcp-bridge` and `doctor` read the saved places after their flags and
  environment variables. A `--studio` or `$BOTMAKER_STUDIO` beats a saved checkout. A saved checkout that has
  moved is skipped.
- `botmaker core` (2026-11-21): `status` (the dashboard's cards, in the terminal), `watch` (its live feed, `--kind`),
  `dashboard` (opens the page, `--print` the link), and `start`, `quit [--force]`, `restart [--force]`,
  `stop [<run_id>|all]`, `open <dir>`, `close [--keep-run]` and `reload`, each one of the core's MCP tools. Only
  `start`, `open` and `restart` start a core. Exit 0 done, 1 refused, 2 no core. The token is sent only to a core
  that proves it holds it (`/mcp-hello`), and only the core's own dashboard link is opened.
- `mcp-bridge` marks the answer it gives with no core (`_meta {"botmaker/unreached": true}`).
- `SchemaFilesTest` (catalog trust, phase 6): the catalog's `schema/` files (entry, advisory, catalog.json; JSON
  Schema 2020-12) accept the records' JSON and every file the catalog holds, and refuse what the check refuses;
  `json-schema-validator` at test scope only. Skipped where botmaker-catalog is not checked out beside the cli.
- Security advisories (catalog trust, phase 5): `advisories/BMA-<year>-<NNNN>.json` in the catalog, filed by an
  admin with `botmaker advisory new`, then only `extend`ed or `withdraw`n through its own pull request. `EntryGate`
  refuses anyone but an admin, an id out of sequence or not the file's name, a repo no entry has (current or former
  slug), a tag no approved release has, any other edit and a deletion. `catalog.json` lists the active ones.
- Rename and move (catalog trust, phase 3). An entry carries `formerly`, its former slugs oldest first, and so do
  `catalog.json`'s rows. `EntryGate` accepts a move: one entry file removed and one added, `repo` the new slug and the
  old one appended to `formerly`, both slugs one GitHub repository id (`EntryFacts.Repo.id`); `formerly` changes by
  nothing else. `ListingPolicy` merges a move. `IndexCommand` moves an entry itself when GitHub renamed or
  transferred its repository, and the index workflow commits it with `catalog.json` — no pull request, which the
  workflow's token could not get checked.
- Yank (spec `2026-11-21-catalog-trust-design.md`, phase 2). An approved release can carry `yanked: {reason, at}`.
  The catalog lists it, and no picker offers it (`Catalog.Plugin.pickable()`, `Catalog.Bot.pickable()`).
  `botmaker bot|plugin yank --repo <o/r> --release <tag> --reason "…"` opens the pull request, and `--undo` lists the
  release again. `EntryGate` accepts a yank or an unyank of one release only, by the entry's controller or an admin.
  The reason is 1 to 300 characters, and `at` is no more than a day ahead of the check (a check run again days
  later still passes). `bot list` and `plugin list` print the newest release not yanked. A new release is never listed yanked,
  and a yanked release is otherwise never edited.
- `catalog.json` schema 6 (spec `2026-11-21-catalog-trust-design.md`, phase 1). A release has a `publishedAt`, and
  an entry has an `updatedAt`, the time of its newest release. A bot release has `downloads`, its `.bmk`'s GitHub
  download count, which is absent when there is no `.bmk`. A bot release also lists `platforms`. A bot has
  `downloads`, the sum over its releases. Fields were only added, so a schema-5 reader reads it.
- `catalog.Platform` (`linux`, `windows`, `macos`): the systems a bot's pom names in `botmaker.platforms`. When the
  pom names none, the bot runs on all of them. The entry check refuses an id it does not know.
- `botmaker bot publish --platforms linux,windows` writes the pom property and commits it before the tag.
  `PublishRequest.platforms` does the same for Studio. `Poms.setProperty` writes one property.

### Changed

- Built against botmaker-studio-api 0.19.1 (was 0.19.0).
- Built against botmaker-plugin-host 0.14.1 (was 0.14.0).
- Built against botmaker-plugin-archetype 0.11.1 (was 0.11.0).
- Built against botmaker-java 0.4.1 (was 0.4.0).

## [0.14.0] — 2026-11-21

### Added

- `botmaker tool [<plugin> [<operation>]] [--project <dir>]` runs any plugin's operations from the shell: its
  assistant tools and its declared runs, as BotMaker's core lists them (its new `operations` tool). With no plugin it
  lists the plugins with operations; with a plugin, its operations; with an operation, it runs it. A tool prints its
  reply (exit 1 when it refuses); a run is followed as `bot run` follows one, with the same exit codes and Ctrl+C. It
  takes no operation's arguments: the bot is the configuration, so a run starts with what it reads from the bot (its
  launch target, its parameters), and a tool that needs values is refused, naming them, and left to Studio and the
  assistant; the list says which. A plugin is named by its artifactId without `botmaker-` (`sdk`) or by
  `groupId:artifactId`; a short name two plugins share is refused, listing both. The bot is `--project`, or this
  folder when it holds one. With no bot, tools still work and a run is refused: a run needs a bot.
- `botmaker update` replaces the jar it runs from with the latest release's `botmaker-cli-all.jar`, checked against
  the release's `checksums_sha256.txt` first; a jar that does not match is deleted and the old one kept. On Windows,
  which locks a running jar, the checked jar waits beside it as `<jar>.new` and takes its place when the command
  ends, or at the next start. A package manager's copy, JBang's and the Claude plugin's pinned copy are left to them,
  and the command says who updates each. `com.botmaker.cli.update.ReleaseChecksums` is the one checksum check, which
  Studio's updater uses too.

### Changed

- Every file states its license and copyright by REUSE (`REUSE.toml`, `LICENSES/`), every Java source starts with
  its SPDX header, and the `reuse` workflow checks both on each push. `THIRD-PARTY.txt` lists the licenses of the
  libraries the `-all` jar ships.
- Licensed under PolyForm Noncommercial 1.0.0, copyright LiQiyeDev: free for any noncommercial use, commercial use
  needs a license from LiQiyeDev. Releases up to v0.13.1 stay CC0 1.0.
- Built against botmaker-studio-api 0.19.0 (was 0.18.0).
- Built against botmaker-plugin-host 0.14.0 (was 0.13.0).
- Built against botmaker-plugin-archetype 0.11.0 (was 0.10.0).
- Built against botmaker-runlog 0.2.0 (was 0.1.0).
- Built against botmaker-java 0.4.0 (was 0.3.0).

## [0.13.1] — 2026-11-16

### Fixed

- The release carries `botmaker-cli-all.jar` again. v0.12.0 and v0.13.0 published none: the tag's job found the
  release page sluice had written and refused to add to it. It now attaches the jar and leaves the notes.

## [0.13.0] — 2026-11-16

### Added

- `botmaker bot run --runs N` starts N runs of the bot, each dealt its own row of the bot's pools: what can run is
  shown first and the start asked (`-y` starts without asking). `--dry-run` only shows the count, `--all-or-none`
  starts none unless all can (exit 3), and `--pin [run:]pool=value` fixes a pick. Needs a core with `run_bot`'s dry
  run.
- `plugin validate` asks a plugin's `pools()` with its other surfaces, and refuses a pool that fills a parameter the
  plugin's values do not declare, or a value of this PC (2026-11-15). It asks for no candidate: those are a PC's data.

### Changed

- Built against botmaker-studio-api 0.18.0 (was 0.17.1).
- Built against botmaker-plugin-host 0.13.0 (was 0.12.1).
- Built against botmaker-plugin-archetype 0.10.0 (was 0.9.1).
- Built against botmaker-java 0.3.0 (was 0.2.1).

## [0.12.1] — 2026-11-13

### Added

- `botmaker ai <tool> [-C <folder>] [--allow-shell] [-- <tool args>]`: Claude Code, Codex, Gemini CLI or opencode
  started in a bot's folder with no Studio, pointed at this cli's own `mcp-bridge` and denied its file edits as the
  Assistant window denies them; refused outside a bot's folder (no `pom.xml`, or a plugin's). Ctrl+C is the tool's.
  Arguments after the tool's name go to it (`botmaker ai codex -- exec "…"`). On Windows, when the tool is a `.cmd` (an
  npm install), an argument with a line break, a `"` or a `%` is refused: `cmd.exe` would cut it at the line break
  (the tool going ahead on the prompt's first line), expand `%NAME%`, or run what follows a `"` and `&` itself.

- `botmaker mcp install <tool> [--dev [--umbrella <dir>]] [--print]`: BotMaker's MCP server, named
  `botmaker-studio` as `botmaker ai` names it, in the tool's user settings, so every session of a tool you start
  yourself has the tools. Claude Code through its own `claude mcp add --scope user`; Codex's `~/.codex/config.toml`
  (`$CODEX_HOME`), opencode's `~/.config/opencode/opencode.json` and Gemini CLI's `~/.gemini/settings.json` get only
  the server's entry, an earlier one replaced, the rest kept, and a file it cannot be sure of (comments, a
  multi-line string, the server named another way) left alone with the entry printed. `--dev` registers an umbrella
  checkout's newest built `-all` jar with `--umbrella` (and this shell's `MAVEN_HOME`). It adds no guard.

- `BotGuard` guards every client in a bot's folder, not only Claude Code: `opencode.json` (`permission.edit` deny,
  `bash` ask), `.codex/config.toml` (`sandbox_mode = "read-only"`, which Codex reads once the folder is trusted) and
  `AGENTS.md` (how to work on the bot: through the MCP tools only, written when missing and never rewritten). Each
  file only gains what it lacks; a setting the user gave another value, a link, or a file that is not strict JSON is
  left alone and reported (`Guard.warning`; `botmaker ai` prints only its own tool's). No file names the MCP server,
  whose command is the machine's. The three new files are kept out of the bot's versions by `.git/info/exclude`, so
  Publish does not find the tree dirty. `ensure` returns each client's `Guard` and prints nothing.

- `botmaker ai opencode` and Studio's opencode session pass their permissions as `OPENCODE_CONFIG_CONTENT`, which
  outranks the bot's own `opencode.json`: its `bash: ask` no longer undoes a denied shell.

- `com.botmaker.cli.ai`: `AiTool` (the AI command-line tools BotMaker starts: Claude Code, Codex, Gemini CLI,
  opencode, each denied direct file edits in its own vocabulary) and `BotGuard` (a bot folder's
  `.claude/settings.json` rules) moved here from `botmaker-core`, ready for a cli command that starts a guarded
  session with no Studio (next). `AiTool.Connection` is sealed: `Http` (Studio's endpoint and token, as before) or
  `Stdio` (a command speaking MCP on its streams, `botmaker mcp-bridge`), written in each tool's own config format.

- `mcp-bridge --umbrella <dir>` (or `$BOTMAKER_UMBRELLA`) starts BotMaker's core with no Studio ever started on
  this computer: with no saved `core-command.json`, it resolves the checkout's built Studio classpath offline
  (`maven-dependency-plugin:3.6.1:build-classpath`, into `core-classpath.txt`) and saves the command a Studio would.
  It is Studio's classpath, not the core's, so the core says Studio's version and a Studio started later takes it.

### Changed

- `BotGuard` writes one path rule, `Edit(./src/**)`, which Claude Code applies to every file-editing tool, and removes
  the `MultiEdit`/`Write`/`NotebookEdit(./src/**)` rules it wrote before: Claude Code warned about them on every
  start. `AiTool.CLAUDE_EDIT_TOOLS` no longer names `MultiEdit`, which is no tool now.

- `Version`, `Level` and `Jitpack` move from `com.botmaker.cli.release` to `com.botmaker.cli.publish`; `Jitpack.waitFor`
  takes a coordinate and tag (`groupId`, `artifactId`, `tag`) instead of a release module.
- Built against botmaker-studio-api 0.17.1 (was 0.17.0).
- Built against botmaker-plugin-host 0.12.1 (was 0.12.0).
- Built against botmaker-plugin-archetype 0.9.1 (was 0.9.0).
- Built against botmaker-java 0.2.1 (was 0.2.0).

### Removed

- `botmaker release` and the release library, `com.botmaker.cli.release` (plan, forcing, gates, `Runner`, resume):
  sluice releases BotMaker now, from the umbrella's `./release.sh` or sluice-desktop. `botmaker release` prints where
  it went and exits. With it go `Publish.listRelease`/`awaitRelease` (sluice's after-tag step runs `plugin publish
  --tag`) and `ReleaseListing`.

### Fixed

- Maven on Windows: `mvnw.cmd`, then `%MAVEN_HOME%\bin\mvn.cmd`, then `mvn.cmd` on the PATH. It named the POSIX
  `mvn` script, which Windows cannot run, so `start_studio`, `plugin run` and every Maven step failed there.
- The catalog's check fills a bot's `params/` package from its committed `starting-params/` before it compiles the
  tag (`StartingParams`), as Studio does on open. `params/` is never in a tag, so a bot with a `@Param` group of its
  own (SwordXStaff's `Progress`) failed with `cannot find symbol`, although it compiled on its author's machine.

## [0.12.0] — 2026-11-10

### Fixed

- `plugin validate` on a published jar no longer fails `holders` for a holder that links JavaFX: the contract
  wraps the `NoClassDefFoundError` in its own "could not be loaded", which the check now reads by its cause and
  lists as not asked, as it did a bare one. It had refused the SDK v1.10.0's publish (editors, overlay, run
  overlay).

### Changed

- Built against botmaker-studio-api 0.17.0 (was 0.15.0).
- Built against botmaker-plugin-host 0.12.0 (was 0.11.0).
- Built against botmaker-plugin-archetype 0.9.0 (was 0.8.0).
- Built against botmaker-java 0.2.0 (was 0.1.0).

## [0.11.0] — 2026-11-10

### Fixed

- `plugin validate` reads a varargs link (`.serves(Goal...)`) as its elements, as it reads a factory's varargs tail,
  and writes a managed value's first value by name when it equals one of its type's constants (`Plan.NONE`) instead
  of rebuilding it; both refused the SDK.
- CI checks out and installs `botmaker-runlog`, which the pom resolves at its `-SNAPSHOT`.

### Changed

- botmaker-java is a plain dependency (2026-11-09, the user's call), so the main artifact now brings it and JDT. A
  `.bmk`'s main class is read from a parse (`BotEntry`): a comment or a string naming `main` no longer counts, and a
  `main` in a member class gives its top-level class. Only picocli stays optional.
- JDT comes through the optional `botmaker-java`, whose pom alone names its version (2026-11-05). The main artifact
  still brings neither, and the `all` jar still carries both.
- `mcp-bridge` forwards to BotMaker's core and works with no Studio (2026-11-05). A client's request that finds no core
  starts one with the command the last Studio saved (`core-command.json`), under `core.lock`; with none saved it says to
  start Studio once. `start_studio` waits until Studio is attached to the core, not just until the core answers.
- `mcp-bridge` checks the hello proof over `<port>:<nonce>`, as the core now signs it (2026-11-05): a proof relayed from
  another port fails. A bridge and a Studio from before this change do not recognise each other.
- The release library knows `botmaker-core` (2026-11-05): `botmaker release --core`, decided and tagged after the SDK
  and before Studio. The contract, `botmaker-java`, plugin-host, the run log, the cli, shared and session force it; it
  forces Studio. Studio pins it since the same day (`Module.STUDIO`'s upstreams).

- The fallback constants follow `MavenService` into the core (2026-11-05): `Fallback.HOLDER` is `CORE`, so a core
  release bumps `SDK_FALLBACK_VERSION` and `CONTRACT_FALLBACK_VERSION`, `FallbackVersionsGate` runs for `--core`, and
  `--sdk` forces `--core` where it forced `--studio`. A full release now waits on the core's JitPack build too.

- `MigrationCheck` and `repair.Members` parse at `JavaLevel.LATEST` (2026-11-05): `botmaker-java`'s parser takes a
  level on every entry, and neither reads a bot's pom.

- The release library knows `botmaker-java` (2026-11-04): `botmaker release --java`, tagged after the plugin parent
  and before plugin-host. The contract forces it; it forces plugin-host, the cli, the SDK and Studio. A bump level on
  a module never tagged now releases the version its pom says rather than v0.0.1.

- `SourceParser` comes from `botmaker-java` (2026-11-04), an `optional` dependency like JDT: the main artifact's
  consumers download neither, and the `all` jar carries both.

- `plugin validate`'s migration check and `bot repair` parse through plugin-host's `SourceParser` (2026-11-04), the
  one text-to-tree entry.

### Added

- **`botmaker bot run [<folder>] [--entry <title>]`** (2026-11-05): runs a bot from the terminal with no Studio.
  BotMaker's core opens it (found, or started as `mcp-bridge` starts it) and runs its main or a declared run. The bot's
  output streams to stdout, and the command's own lines go to stderr. It ends by saying how the run ended and where
  its `run.jsonl` is. Ctrl+C stops the run. Exit codes: 0 the run ended, 1 the bot did not start, 2 it could not be
  opened or the core not reached, 130 stopped.
- **`plugin validate` refuses an open set sharing its holder** (2026-11-04): a holder is one open set or marked
  methods, with parameters beside either, because the host writes a missing holder from its first value.

- A `.bmk` carries `starting-params/`, so a run copy fills its private `params/`. The hash changes only for a bot with
  that folder. A Studio older than this release refuses such a file.
- `plugin validate`'s `managed` check passes a method value holding a list or other container the host's grammar
  writes, as it does a generic parameter; the SDK's `launchTargets` is one since 2026-11-04.
- A release of `botmaker-plugin-host` forces the SDK, which now pins it: a running bot writes its own during-a-run
  values through the host's grammar.
- A test pins that a `.bmk` takes nothing under `.botmaker/`, a plugin's state of the bot included.
- `Reports.filtered` keeps a report's other lines (`Report.lines`), filtered alike.
- **`botmaker reports [--repo o/r | --run <folder>] [--group-by <dim>] [--level warn|error] [--since <date>]
  [--json]`**: counts a bot's problems from the GitHub issues its runners sent (through `gh api`) or from run logs
  on this computer. `com.botmaker.cli.reports` (`IssueReports`, `RunReports`, `ReportsText`) is a library Studio
  uses too. Issues are cached in `~/.cache/botmaker/reports/<owner>/<repo>/`, refreshed by `updated_at`, rebuilt
  when deleted, and read alone when GitHub cannot be. The cli pins `botmaker-runlog`, so runlog forces cli.
- **`botmaker release --runlog`**: `botmaker-runlog`, the run log's format, is a module of the release. It pins
  nothing, is decided and tagged before the cli, and forces shared, which pins it.

## [0.10.1] — 2026-11-01

### Added

- `plugin validate` has a `migrations` check: it warns, and never refuses, on each element of the plugin marked
  `@Deprecated(forRemoval = true)` with neither a `@Migrate` rule in its sources nor `@Migrate.Dropped("why")`.

### Changed

- `plugin validate` tries a class's fresh value on the declaration a host writes it with (the contract's
  `ComponentType.writer`), so a class written by several factories with no `.when` is not refused for the
  factories that do not rebuild it.

## [0.10.0] — 2026-11-01

### Added

- A publish refuses from a `botmaker/saved/*` branch, Studio's saved states.

- **`com.botmaker.cli.repair`, a silent library:** a project on disk against its repair point gives a typed damage
  report, one row per damaged thing, pom first. Members are read by JDT's recovered tree, trusted only as far as the
  damage can be bounded. Nothing uses it from the command line yet. `all` jar now carries JDT; the main artifact does
  not bring it (`optional`).

- **Arch Linux: `botmaker-bin` on the AUR** (`packaging/arch/PKGBUILD`): each version tag's `aur` job fills in the
  version and the sha256 of the release jar and the launcher, and pushes the package. It installs the same jar,
  `/usr/bin/botmaker` launcher and bash completion as the rpm and deb, and provides the `botmaker` that the AUR's
  `botmaker-studio-bin` depends on. Without the `AUR_SSH_PRIVATE_KEY` secret the job checks the package and
  pushes nothing.

### Fixed

- `plugin validate` round-trips a type's fresh value only through the declaration that writes it (`writes`), so a
  class written by several factories, each `when` its own values, passes: the SDK's `Element`.

- **The release's JitPack check probes `botmaker-plugin-parent` as a plugin inherits it** (`CleanRoom`): the
  probe names it as its `<parent>` and resolves the contract and toolkit it manages, instead of asking for a jar
  a pom-only module never ships. plugin-parent v0.1.0 was reported broken though JitPack served it.

## [0.9.0] — 2026-10-28

### Added

- **`botmaker plugin new` names the classes after the plugin** (2026-10-28): `discord-notifier` makes
  `DiscordNotifierPlugin`, `DiscordNotifierTypes`, … (`--class-prefix` to choose; a trailing `-plugin` is dropped),
  in the sources, the pages, the file names and the pom's `botmaker.plugin`. The copy carries a starter
  `CHANGELOG.md` and the default `icon.png`, copied as bytes.
- **`botmaker plugin new --minimal`**: the pom, a plugin class with an empty `declare()`, its one
  `PluginTests.assertDeclared` test, a short README, the changelog and the icon; no example. The archetype's
  template zip carries the variant under `minimal/`.
- **Two validator checks** (2026-10-28): `holders` asks every surface of every judged plugin, so a holder with no
  constructor taking nothing, or one that throws, fails naming it (a surface that links JavaFX on a classpath with
  none is listed as not asked); `plugin-files` warns when the plugin's own output has no
  `META-INF/botmaker/changelog.md` or `icon.png`. A warning is the new `Status.WARN`, which never fails a run.
- **The release's CI check knows a `<parent>`** (2026-10-28): `CiDepsGate` refuses a module whose pom names a
  BotMaker module as its parent at a `-SNAPSHOT` (the archetype and basics name `botmaker-plugin-parent`) while its
  `ci.yml` never checks that repository out.

### Changed

- **plugin-basics pins the plugin parent** (2026-10-28), not the contract and the toolkit: `Module.upstreams()`
  says so, and a `--plugin-parent` release forces `--plugin-basics` (which still forces `--sdk`).

### Changed (breaking)

- **The cli owns a plugin's pom and its JitPack build** (2026-10-27).
  - `botmaker plugin new` takes `--owner` (default: `gh`'s account) instead of `--group`: the coordinate is
    `com.github.<owner>:<artifact-id>` from the start, and the default package `com.github.<owner>.<name>`. It writes
    `jitpack.yml` and `.jitpack/build.sh` + `statx.c` (`JitpackFiles`: this module's `.jitpack` copy of the
    umbrella's script, put in the jar at its build).
  - `botmaker plugin publish` refuses a `-SNAPSHOT` `<parent>` before tagging, and writes and commits the JitPack
    files when the folder's differ from the jar's (`PublishHost.commitFiles`; a host that publishes no plugin refuses
    it by default). Without them JitPack built a new plugin on its default JDK, which fails `release 25`.
  - New `botmaker plugin upgrade [--to <tag>]`: `botmaker-plugin-parent` moved to its newest GitHub Release by
    its version literal, as a release moves a parent pin (a `-SNAPSHOT` parent no repository serves moves too),
    then compiled and validated.
  - New `botmaker plugin declare [class]`: `botmaker.plugin` set to the one direct `DeclaredPlugin` subclass (or the
    one named) by `versions:set-property`, added to `<properties>` when missing. `LOADS` offers it, and words a pom
    without the property as "no `botmaker.plugin` in pom.xml" (a jar's: "in the pom in <jar>", with the flatten
    `properties` hint). `PluginClasses` finds the candidates for both.
- **`botmaker plugin new --parent <version>` replaces `--studio-api` and `--toolkit`** (2026-10-27). The example
  plugin's pom names `botmaker-plugin-parent`, which pins the contract and the toolkit together; the copy finds the
  parent from the repository (`<relativePath/>`) and says which parent it names.
- **The release library knows `botmaker-plugin-parent`** (`--plugin-parent`): reactor and tag order after the
  toolkit; the contract and the toolkit force it, it forces the archetype (which they still force directly, so one
  refusal names all three). The archetype pins it as its `<parent>`, not a property: `Module.pinnedAsParent()`,
  read by `PomVersions.property`, and its version literal moved by `Runner.replace` (any mojo would first resolve
  the `-SNAPSHOT` parent it replaces; the release commit moves it before `versions:set`, back to snapshot after),
  also in `BuildsAtPinsGate`'s throwaway tree. `PomVersions.projectVersion` reads a pom with a parent instead of
  refusing it.
- **The catalog reads a plugin's contract floor through `botmaker-plugin-parent`**: a contract dependency with no
  version takes `botmaker.studioapi.version` from the parent's pom at the tag the plugin names, under the plugin's
  own properties (`PomFacts`, `Poms.parent`).

- **A plugin is its pom's coordinate; the plugin id is gone** (2026-10-27). The validator reads which plugin a jar
  is from the one pom in it that sets `botmaker.plugin` (plugin-host's `PluginPoms`), never from a services file or
  `StudioPlugin.id()`. The `id` check is `declared`: every pom naming a plugin names one a host loads (one per jar,
  a `public final` direct `DeclaredPlugin`, each coordinate once), and a catalog entry's plugin is the one with the
  entry's coordinate (`PluginSubject.entry`, groupId compared without case). A plugin's own report lines name it by
  class; `LOADS` says which `botmaker.plugin` to write when a pom names none.
- **Catalog schema 5**: a plugin entry is `{repo, releases}`, filed as `plugins/<owner>__<repo>.json` like a bot's;
  `catalog.json`'s plugin rows have no `id`, and a pin names its plugin by `repo` (`DerivedFacts.Pin`).
  `PluginChecks.idFindings` and the claimed-id set are gone; `Publish` names the entry from the repository, and
  `Checks.Result` carries no plugin id.
- `botmaker plugin new` has no `--plugin-id`: it moves the pom's `botmaker.plugin` class into the new package.
  `botmaker plugin unpublish` takes `--repo <owner/name>`, as `bot unpublish` does.

## [0.8.1] — 2026-10-25

### Fixed

- **A `.bmk` has the same bytes in every time zone** (2026-10-25): its entries were dated 1980-01-01 00:00, which
  east of Greenwich is before 1980 in UTC, so Java added a timestamp in the computer's own time zone. A file
  written in Paris did not match the catalog's rebuild, which runs in UTC (Firestone 1.0.3: "The .bmk on the
  release is not the one its commit builds"). Entries are dated 1980-02-01 now, and every `.bmk`'s sha256 changes
  once.

## [0.8.0] — 2026-10-25

### Added

- **`start_studio` takes `home` and `ui`** (2026-10-25): the bridge starts Studio with `BOTMAKER_HOME` set to the
  sandbox folder given, and `BOTMAKER_MCP_UI=1` when `ui` is true, so a client can try a dev Studio on a sandbox
  and drive its windows with Studio's `ui` tool. With no `project`, Studio opens on the bot list.

### Fixed

- **A `.bmk` packs the jars Maven Central does not serve, whatever their groupId** (2026-10-25). It packed every
  `com.github.*` jar, so a Central jar under that groupId (`com.github.jai-imageio:jai-imageio-core`) was packed,
  and the catalog's check refused the release because JitPack does not serve it (Firestone 1.0.2). Now Central is
  asked once per jar (its `.jar.sha256`, else its `.sha1`): a jar it serves with the same bytes is listed, every
  other is packed, and the catalog's check asks the same. Writing a `.bmk` needs Maven Central to answer.
- **A bot whose pom has no `<name>` is named after its repository**, not its artifactId (Firestone's `.bmk` was
  `gamebot-1.0.2.bmk`).
- **`botmaker bot export` finds the repository in a clone never published**: it reads `origin`, `mine`,
  `upstream`, then `original`, and refused a clone that had only `original`.

### Changed

- **`botmaker bot new --from` names the author's remote `upstream`** (2026-10-25), git's usual name and Studio's
  since the same day; it was `original`. Studio renames an older clone's `original` when it opens it.

## [0.7.0] — 2026-10-25

### Added

- **`botmaker bot export` writes the bot as a `.bmk`**, the file someone who only runs bots opens in BotMaker. It
  is made from a tagged commit with a clean tree, packs the pom, icon, sources, resources and the JitPack-built
  jars, and lists the Maven Central jars with their sha256 for the first open to fetch. The same commit gives
  the same bytes on any machine; the command prints the path and the sha256. `com.botmaker.cli.bmk` writes and
  opens the file (each entry and jar checked before anything is written). `BotFile.peek` reads a file's
  `bot.json` without unpacking it (its owner, repository and tag must each be a plain folder name), and
  `BotFiles.head` is the one reading of the pom and sources that every writer of a `.bmk` uses.
- **A bot release in `catalog.json` may carry `bmkSha256`**, the sha256 of its `.bmk`, which Studio checks an
  opened file against. Optional: no release has one until publishing attaches the file.
- **`botmaker bot publish` attaches the bot's `.bmk` to its GitHub Release** and pins its sha256 in the catalog
  entry (`bmkSha256`, after `commit`). A folder that moved past the tag lists the release without one.
  `PublishHost` gains `bmk` and `uploadAsset` (the cli's: `gh release upload --clobber`).
- **The catalog's check rebuilds a pinned `.bmk`** from the release's commit, in the same untrusted build that
  compiles it, and refuses a release whose attached file is missing or differs ("The .bmk on the release is not the
  one its commit builds."), or that packs a catalog plugin jar other than the pinned one. **`icon.png`**, when a
  bot has one, must be a PNG of at most 512 KB, in the catalog's check and the author's own.
- `com.botmaker.cli.BotExport`: the one writer of a folder's `.bmk` for `bot export`, the publish and the check.
  `EntryFacts.releaseAssetSha256` hashes a release's file as GitHub serves it.

- **`catalog.json` lists, for each plugin release, the other catalog plugins its pom declares** (`plugins`, the
  same `{id, version}` pins a bot release carries; omitted when there are none). Read from the pom at the pinned
  commit as data, like the rest of a plugin's facts; a pin naming the plugin itself or an id the catalog lacks is
  left out. Studio's New Project uses it to lock a plugin another one brings. The schema stays 4: older readers
  ignore the field.

### Fixed

- **The release's CI-checkout gate no longer counts a repository named only in a `ci.yml` comment.** Studio's
  workflow mentioned `botmaker-cli` in a comment, so the gate passed while Studio's CI could not resolve the cli
  snapshot it depends on.

## [0.6.0] — 2026-10-24

### Changed

- **A catalog entry lists every approved release, each pinned** (`catalog.json` schema 4). A plugin's entry is
  `{id, repo, releases: [{tag, commit, jarSha256, pomSha256}]}`, a bot's `{repo, releases: [{tag, commit}],
  detached?}`, oldest first; the single `tag` is gone and not read. A pull request creates an entry with one
  release, appends one, removes some, or changes a bot's `detached`; an approved release is never edited or
  reordered and an entry's `repo` never changes (`EntryGate.Change`). The check runs on the appended release only,
  refuses a tag that no longer points at the pinned commit, and refuses a plugin whose JitPack jar or pom no longer
  hashes to its pins; a bot is built at its pinned commit. `catalog.json` lists each entry's releases newest first
  with their pins and facts, each pom read at its commit, and leaves out a release whose GitHub Release is gone.
- **`plugin publish [patch|minor|major]` and `bot publish [patch|minor|major]` run in the folder and name
  nothing.** The repository is the folder's `origin` (`--repo` must agree; a bot with none gets one created), the
  version the newest `vX.Y.Z` bumped (`patch` by default, `v0.1.0` first) or `--tag`; `HEAD`'s released tag the
  catalog lacks is listed instead of bumping, so a re-run after a failure finishes it. The folder is checked before
  anything is tagged, then the command pushes, tags, releases, waits for JitPack (a plugin; a build `Error` stops
  with its log and opens nothing), checks the jar, pins the release and opens the pull request appending it.
  `--dry-run` checks and tags nothing. `--no-build`, the "no `--repo` = dry run" branch and `bot publish`'s fixed
  `v0.1.0` are gone.
- **`plugin unpublish` and `bot unpublish` take `--release <tag>`** to remove one release; the last one removes the
  entry.
- **A release lists its plugins' new tags in the catalog.** After the verify pass, each released plugin the
  catalog lists gets a pull request appending its tag, once the tag's GitHub Release is out (`Release.run` takes a
  `CatalogStep`; `ReleaseListing` is the publish library's). The result is the release log's `## Catalog` section;
  a refusal is a `catalog` error and stops nothing. `--dry-run` only names them.
- **An admin in `publishers.json` passes the publish's own rule 4**, as the catalog's check lets them.
- **A publish runs through a `PublishHost`**, the folder's git and GitHub as the signed-in account: the cli's is
  `PublishHost.commands` (`git` and `gh`), and Studio's Publish brings its own (JGit and its sign-in). `Publish.run`,
  `NextVersion.decide` and `PublishTarget.of` take the host; `CatalogPr.unpublish` takes its pull-request opener.
- **A cli release forces a Studio release**: Studio's pom pins the cli's main jar.

### Added

- **`com.botmaker.cli.publish`**, the silent library both publish commands are (`Publish`, `NextVersion`,
  `PublishTarget`, `CatalogPr`, with a `Listener` and a `StepRunner`), for Studio's Publish and the release library
  to call. `Jitpack.waitFor` takes any coordinate.

## [0.5.0] — 2026-10-23

### Changed

- **`bot new --from owner/repo` clones the bot, linked to its author.** It clones the newest release (or `--tag`),
  starts branch `main` there and names the remote `original`, as Studio's Browse Bots does; nothing is renamed, so
  the author's later releases merge in. `--package` is for a blank project only.
- **`bot publish` lists the bot in the catalog.** After the repository and the release it runs the catalog's rules
  on the entry `bots/<owner>__<repo>.json` (`{repo, tag}`), then opens its pull request on
  `BotMakerDev/botmaker-catalog` with `gh` (a fork unless you can push there), which the catalog's checks merge.
  `--repo` is required; `--description` and `--tags` are gone (the catalog reads the repository's own).

### Added

- **An admin may change anyone's catalog entry and the ranks.** `EntryGate --author-id <id>`: when the pull
  request's author is an admin in the catalog's current `publishers.json`, by account id, the rules on who controls
  the repository and the existing entry pass; the release must still be published and the kind's checks still run.
  A pull request that changes `publishers.json` alone (`PublishersCheck`) passes only for an admin, keeps at least
  one admin and lists no account twice, and `ListingPolicy` merges it with no daily limit.
- **`com.botmaker.cli.catalog`, the model of `botmaker-catalog`** (one list of bots and plugins, replacing the
  plugin registry and the topic): entry files `bots/<owner>__<repo>.json` (`{repo, tag}`) and
  `plugins/<id>.json` (`{id, repo, tag}`), `publishers.json` ranks (`Rank`: admin, trusted, community, by owner
  account id), and `CatalogBuilder`, which derives `catalog.json` — rank, coordinate, GitHub's description, topics,
  stars and fork parent, a plugin's name and pom facts, a bot's catalog plugins. A row the build could not derive
  keeps its previous facts while its tag is unchanged; `builtAt` moves only when the content did.
- **The catalog's check, merge policy and index** (`com.botmaker.cli.catalog`). `EntryGate` refuses a pull request
  unless it changes exactly one entry file (no symbolic link, no name differing only by case from a listed one),
  the file is its schema and named after its content, its author made the GitHub Release at `tag` (a release made
  by `github-actions[bot]` passes only for the repository's owner), an existing entry is changed or removed only by
  whoever controls its base copy, and the release is published. `BotChecks`: the pom pins a catalog plugin at a
  released version, the bot compiles, a class holds `public static void main(String[])`. `PluginChecks`: JitPack
  serves the coordinate at `tag`, `plugin validate`'s checks pass on it, and the jar's plugin id is the entry's.
  `ListingPolicy` merges, waits (a fourth new entry in 24 hours) or holds, with no manual path. `IndexCommand`
  writes `catalog.json` from GitHub's facts and each pom read as data (`PomFacts`), running no entry's code.
  `EntryGate` takes the changed paths only after `--` or from an `@file`, never as flags. `--part rules` checks
  rules 1–5 only and `--part kind` the kind's checks only, so the catalog runs an entry's code in a step that holds
  no token.
- **`plugin publish` writes a catalog entry**, `plugins/<id>.json` with `{id, repo, tag}`, checks it by the
  catalog's rules (a published GitHub Release at the tag, made by you) and opens its pull request on
  `botmaker-catalog`. `--name`, `--description`, `--tags` and `--min-contract-version` are gone: the catalog
  derives the name, the contract version and the editor dependencies from the pom at the tag, the rest from GitHub.
- **`bot unpublish --repo owner/repo` and `plugin unpublish --id <id>`** open the pull request removing the entry,
  after checking you control it; the repository and its releases stay.
- **`bot list` and `plugin list`** print what `catalog.json` lists, with each row's rank (Official, Trusted,
  Community).
- **The catalog's bot check builds with a cleared environment** (`Mvn.runUntrusted`): the system Maven, never the
  project's `mvnw`, only `PATH`, `JAVA_HOME`, `MAVEN_HOME`, `LANG` and `TMPDIR` plus an empty `HOME` (no `gh`
  login, `settings.xml` or SSH key to read), at most 20 minutes, then killed with every process it started.

### Removed

- **Templates and the gallery repository.** `release --gamebot` and its template pin, gate and GitHub Release step;
  `bot publish --template` and `--dry-run`, the release archive check and the gallery pull request; the
  `com.botmaker.cli.gallery` package (`GalleryGate`, `CatalogBuilder`, `ListingPolicy`, tiers, vetting records).
- **The plugin registry's gate**, `com.botmaker.cli.registry` (`RegistryGate`, `Registry`, `RegistryEntry`,
  `Bundled`): the catalog's check replaces it.

- **The `records` check of `plugin validate`**: the contract's `@Records` went with the macro recorder.

### Changed

- **`plugin validate` checks `@Fills` methods** under `TYPES`: a refused method is a problem, a class filled that
  another plugin declares is a clash, and a filled class counts as declared for every part that names it.
- **`plugin new` copies the example plugin bundled in this jar**, no longer `mvn archetype:generate`
  (2026-10-19). `botmaker-plugin-archetype` is a plugin its CI builds and tests; its `template` zip is in this jar,
  and `PluginTemplate` renames the copy: package and directories, plugin id and name, the pom's coordinates, and a
  `.gitignore` at last. No network and no Maven. `--studio-api` and `--toolkit` default to the pins the example
  was released with; `--archetype-version` is gone. A template missing one of its anchors is refused rather than
  copied half-renamed.
- **The release knows the archetype as a plugin**: it pins the contract and the toolkit, and the cli pins it
  (`botmaker.pluginarchetype.version`). studio-api and the toolkit force it, it forces the cli, and the cli's tag
  waits for its JitPack build. `ArchetypePin` is gone: the archetype's tag carries its released pins like any
  module's.

- **`plugin validate`'s `loads` says why nothing loaded, as the line to fix.** Each provider that failed is a line
  of its own, with what its constructor threw; a build with no services file names the plugin classes it holds and
  the line to write in `src/main/resources/META-INF/services/com.botmaker.plugin.api.StudioPlugin`.

## [0.4.0] — 2026-10-18

### Build

- **JavaFX 27** (2026-10-18), from 25.0.4, the contract's version; compile-only, as before.

### Added

- **The validator knows a set of nested classes** (contract `ofClasses`, 2026-10-16): such a set passes when its
  classes' setup type is one a host writes, and a part of its field type (or of its element, when referred to by
  name) counts as writable, since the host writes it as a reference (`Screens.MARKET.beerBuy`).
- **`botmaker mcp-bridge`: Studio's MCP tools over stdio, across Studio's restarts.** An MCP client configured
  with Studio's HTTP endpoint marked it failed each time Studio stopped, until the user reconnected it by hand.
  The bridge is the client's server for its whole session: it reads Studio's port and token from Studio's
  `mcp.json`, forwards each call while Studio runs, answers that Studio is not running while it does not, and
  sends `notifications/tools/list_changed` when Studio comes back or restarts. Claude Code:
  `claude mcp add botmaker-studio -- botmaker mcp-bridge`.
- **The bridge checks it talks to Studio before it sends the token.** A process that took Studio's port while
  Studio was down is asked for `/mcp-hello`'s proof first and gets no token.
- **start_studio** starts Studio from the bridge while it is down: `--studio <command>` (`$BOTMAKER_STUDIO`), or
  `--umbrella <dir>` (`$BOTMAKER_UMBRELLA`) for a dev Studio run by Maven. Its output goes to Studio's cache,
  `studio-run.log`. The tool is listed whether Studio runs or not.

## [0.3.6] — 2026-10-12

### Fixed

- **`--gamebot` makes its tag a GitHub Release**, which is what New Project copies. Tags alone left the
  template's latest release at v0.1.1 (SDK 1.2.3) through v0.2.7.

### Removed

- **The `@ReplacedBy` pointer gate and the validator's `replacedBy` check.** The contract no longer has the
  pointer (studio-api 0.10.0): a bot's author writes `@Migrate` rules instead, so an SDK release no longer runs
  `ApiPointersTest`, and `plugin validate` no longer asks a deprecated type for its replacement.
- **A release opens no plugin-registry pull request.** Moving a released plugin's `verifiedVersion` waited on the
  registry's gate, and the ones for SDK v1.4.3 and v1.4.4 failed it and sat unmerged. Studio installs a plugin
  at JitPack's newest build instead.

## [0.3.5] — 2026-10-12

### Fixed

- **`--gamebot` pins the SDK's newest tag**, or the SDK the run cuts, and is released when its tag pins an older
  one. Its gate compiles it at that tag and names `--sdk` when its `main` needs SDK code no release has.

### Removed

- **A gallery entry has no `requires`.** `bot publish` no longer writes the plugins a bot's pom declares, and the
  gallery gate no longer checks them: the copy went stale at the repository's next release (gamebot's said SDK
  1.2.3 while v0.2.7 pinned 1.4.4). Studio reads them off the release's pom. An old entry's `requires` is read
  past and dropped from the catalog.

## [0.3.4] — 2026-10-12

### Fixed

- **A release refuses a tag that would pin a release JitPack never built.** `PinsResolveGate` asks JitPack for
  every pin a cut module's tag carries on an upstream outside the release, and names the flag to add. On
  2026-10-12 SDK v1.4.3, Studio v1.4.3 and dashboard v0.3.1 were cut pinning botmaker-shared v0.2.4, which never
  built, and all three were broken for good.
- **A release refuses a module that does not compile against the releases its tag pins.** `BuildsAtPinsGate`
  compiles a clean worktree of the module with every upstream outside the release pinned to its newest tag, and
  quotes the compiler. SDK v1.4.3 called a shared method no shared release had; CI, building against shared's
  `main`, was green.
- **Releasing shared forces the dashboard**, which pins it; every pin is a forcing edge now, which a test derives
  from the modules' pins.
- **A module whose tag would pin a newer upstream is released when named**, not skipped as "only docs": its
  published pom differs (`ChangeKind.pinsMove`).
- **A gate whose Maven run could not find an upstream's `-SNAPSHOT` in `~/.m2` skips with the install command**
  instead of refusing the module: the redirect-pointer, plugin, template and builds-at-pins gates all read the
  failure through `MissingSnapshot`. It also names the missing artifact, not the project Maven was building, and
  reads a miss Maven cached ("was not found in … during a previous attempt").
- **`--no-wait-jitpack` stops before tagging on top of an upstream JitPack already failed to build**, asked once
  per upstream this run tagged.

## [0.3.3] — 2026-10-12

### Added

- **`JitpackScriptGate`**: a release refuses a JitPack module whose `.jitpack/build.sh` or `statx.c` differs
  from the umbrella's `tools/jitpack/` or is not committed, or whose `jitpack.yml`'s install does not start
  with it (`--force` overrides).
- **A JitPack failure names a rate limit.** When the build log shows Maven Central's `429 Too Many Requests`,
  the release's error says so: a rate limit on JitPack's builders, not the module.

### Changed

- `GatePlan.JITPACK_MAVEN` is 3.9.9, the Maven every JitPack build now runs, so `JitpackPluginsGate` holds
  plugin prerequisites to it, falling back to JitPack's own 3.6.1 for a module whose script gate was forced or
  skipped.

### Build

- **JitPack builds with `.jitpack/build.sh`**, the umbrella's `tools/jitpack/build.sh`: Maven 3.9.9 and every
  dependency from Google's mirror of Maven Central first, with backoff and Maven's 429 retry, so Central's
  `429 Too Many Requests` no longer loses a tag. The statx shim comes with it.

## [0.3.2] — 2026-10-12

### Added

- `plugin validate`'s `value-types` check reads a deprecated type's `replacedBy()`: it refuses a pointer on a type
  whose class is not `@Deprecated`, one naming the type itself or another deprecated type, one on a type that is
  neither a call nor an enum (nothing to map), one naming an enum for a call or a call for an enum (Studio pairs
  only like with like), and one naming a type no plugin on the classpath lists in
  `types()` (compared by name); a `@Deprecated` declared type with no pointer passes with a note.

- `plugin validate` reads a plugin's own parameters (`ManagedValue.param`). It checks that a generic one starts
  as a value of its type.
- A plugin may change a managed value's shape between releases. Nothing checks it against the previous
  release: Studio's upgrade repairs a bot's values like the rest of its code.

### Fixed

- `plugin validate`'s `types` check accepts a `Class<…>` part when a loaded plugin declares a grouped open set
  (`ofEnums(…).groupedAs(…)`) whose element fits it: the host writes it as a class literal of one of the bot's
  nested enums (`Activities.Collect.class`). It refused the SDK's `Flow.activity(Activities.Collect.class, …)`,
  which stopped a release at the SDK's validation gate.

No source changes since v0.3.0; re-released for updated upstream pins.

### Changed

- `plugin validate`'s `managed` check takes typed ids only (`ManagedValue.method(SdkValue.Id.FLOW)`), as
  the contract now does: their spelling is the enum's, so the lowercase-words pattern for string ids is gone.
  Two declarations of one id still fail.
- `plugin validate`'s `types` check knows withers: a call's factory is checked against the parts before the
  withers', and each wither's argument must be a type a host writes.
- A release whose push fails says what git said, and still moves the pins of that module's dependents and
  records its pointer: its tag and back-to-snapshot commit are local by then. Before, the dashboard kept
  pinning a cli snapshot nobody built, and every later release was refused over it.

### Added

- `botmaker release --sync-pins` moves every `botmaker.*.version` on `main` to its upstream's `main` version
  — what the versions gate refuses, which now names the command — one commit per pin, plus the umbrella
  pointer commit. Previews unless `--execute`; pushes nothing.

## [0.3.1] — 2026-10-10

No source changes since v0.3.0; re-released for updated upstream pins.

### Changed

- `plugin validate`'s `managed` check takes typed ids only (`ManagedValue.method(SdkValue.Id.FLOW)`), as
  the contract now does: their spelling is the enum's, so the lowercase-words pattern for string ids is gone.
  Two declarations of one id still fail.
- `plugin validate`'s `types` check knows withers: a call's factory is checked against the parts before the
  withers', and each wither's argument must be a type a host writes.
- A release whose push fails says what git said, and still moves the pins of that module's dependents and
  records its pointer: its tag and back-to-snapshot commit are local by then. Before, the dashboard kept
  pinning a cli snapshot nobody built, and every later release was refused over it.

### Added

- `botmaker release --sync-pins` moves every `botmaker.*.version` on `main` to its upstream's `main` version
  — what the versions gate refuses, which now names the command — one commit per pin, plus the umbrella
  pointer commit. Previews unless `--execute`; pushes nothing.

## [0.3.0] — 2026-10-10

### Changed

- `plugin validate`'s `managed` check takes typed ids only (`ManagedValue.method(SdkValue.Id.FLOW)`), as
  the contract now does: their spelling is the enum's, so the lowercase-words pattern for string ids is gone.
  Two declarations of one id still fail.
- `plugin validate`'s `types` check knows withers: a call's factory is checked against the parts before the
  withers', and each wither's argument must be a type a host writes.
- A release whose push fails says what git said, and still moves the pins of that module's dependents and
  records its pointer: its tag and back-to-snapshot commit are local by then. Before, the dashboard kept
  pinning a cli snapshot nobody built, and every later release was refused over it.

### Added

- `botmaker release --sync-pins` moves every `botmaker.*.version` on `main` to its upstream's `main` version
  — what the versions gate refuses, which now names the command — one commit per pin, plus the umbrella
  pointer commit. Previews unless `--execute`; pushes nothing.

## [0.2.1] — 2026-10-07

### Changed

- `plugin run` says what a `-SNAPSHOT` plugin needs in Studio: Studio loads one only in a project with dev
  mode on (*Project ▸ Plugins & Libraries ▸ Dev mode*), and Reload picks up each rebuild. The command does
  not switch dev mode on itself. Its no-`--project` hint names *Plugins & Libraries* instead of the old
  *Manage Libraries*.

- The pom carries a real version and names its upstreams' versions, so a tag's pom says what it was built
  against; `.deps.env` is gone and JitPack runs a plain `mvn install` (umbrella
  `docs/refactor/43-real-versions.md`). The release's SDK plugin gate finds the newest
  `botmaker-cli-*-all.jar` instead of a fixed `0.0.0-SNAPSHOT` name, and `CiDepsGate` reads any `-SNAPSHOT`
  pin as a source install.
- `plugin publish`'s snapshot-contract refusal no longer points at `.deps.env`.
- **A release writes real versions into the poms** instead of a `.deps.env`. For each module it makes a
  release commit — its own version and each upstream pin at its released version — tags it, then commits
  the next patch `-SNAPSHOT` and pushes both. A dependent outside the release has its pin moved to the new
  snapshot in the same run. Every edit is `versions-maven-plugin` 2.18.0 (`set`, `set-property`), run
  locally. A failure puts the snapshot back in the working tree before the release stops.
- **New gate, `VersionsGate`:** a module is refused when its pom on `main` is not a `-SNAPSHOT`, or an
  upstream pin differs from that upstream's pom version; `--force` overrides. A pin on a module the release
  does not list is refused even under `--force`.
- A pom whose only change since the tag is versions no longer makes a module read as changed.
- A release now waits for the JitPack build of an upstream that Studio or the dashboard pins, the cli
  included: their package jobs resolve those releases from JitPack instead of building them from source.
- **A release commit pins each upstream by its tag name (`v0.5.0`), not the bare number.** JitPack builds a
  bare `0.5.0` separately from tag `v0.5.0`; the release waited for the `v` build while the toolkit's
  resolved the bare one, which failed, and plugin-toolkit v0.4.0 was published broken.
- A stopped release moves each dependent it never reached for **every** upstream it tagged; it used to move
  a dependent once and leave the next upstream's pin behind.
- `CiDepsGate`'s refusal for an unknown pin points at `Module.propertyKey()`, not `release.sh`'s old table.

No source changes since v0.1.3; re-released for updated upstream pins.

### Changed

- Every coordinate is `com.github.BotMakerDev` (was `com.github.LiQiyeDev`): this artifact, the contract
  `plugin validate` requires and `plugin publish` reads, the archetype `plugin new` generates from, and the
  release's JitPack URLs (`CleanRoom.COORDINATE_OWNER`). Tags already built under the old groupId still
  resolve under it.

- A release stops at a module whose JitPack build failed or never appeared, when a later module of the
  release resolves it. The JitPack wait reads JitPack's build status on every try, so a failed build ends the
  wait at once with JitPack's message (`jitpack failed` in the log, `BROKEN` with the message under
  `## Errors`), where it waited the full ten minutes for the pom and then tagged the next module on top of it.
  The stopped release writes its log and commits the tagged modules' pointers locally, as a failed module
  does. A `Runner` can carry a stop request, read between modules and in each wait, never during a git
  command.

- A release of `--sdk` or `--plugin-basics` opens a pull request on `botmaker-plugin-registry` moving that
  plugin's `verifiedVersion` to the new tag, and the registry's gate runs over it there. Studio installs a
  ticked plugin at that version, and nothing moved it after `plugin publish`, so New Project offered SDK
  v1.1.7 and basics v0.0.1. A pull request that cannot be opened warns; the release is not failed.

- `plugin validate`'s `value-types` check walks every part a component type's factory declares, through the
  host's containers to each leaf, and fails a part no host could write — `part 0 (java.util.List<p.Step>)
  holds p.Step, which no loaded plugin declares`. The fresh-value round trip alone passed a type whose fresh
  value held empty lists, and the first filled one was a value Studio silently could not write.

- `plugin validate`'s `managed` check judges an open set's element type (`openSet(id).of(E.class)`): a class
  no loaded plugin declares fails, since no host could write a constant of it.

- A `--studio-api` release moves Studio's `CONTRACT_FALLBACK_VERSION` to the contract tag it cuts, as
  `--sdk` moves `SDK_FALLBACK_VERSION`, and the fallback gate refuses a Studio release whose constant names
  no published contract tag.

- Built against `botmaker-studio-api` 0.4.0 and `botmaker-plugin-host` 0.2.2: `plugin validate` reads a palette
  with no `@Palette.order`, which that contract release deleted.

## [0.2.0] — 2026-10-05

No source changes since v0.1.4; re-released for updated upstream pins.

No source changes since v0.1.3; re-released for updated upstream pins.

### Changed

- A release of `--sdk` or `--plugin-basics` opens a pull request on `botmaker-plugin-registry` moving that
  plugin's `verifiedVersion` to the new tag, and the registry's gate runs over it there. Studio installs a
  ticked plugin at that version, and nothing moved it after `plugin publish`, so New Project offered SDK
  v1.1.7 and basics v0.0.1. A pull request that cannot be opened warns; the release is not failed.

- `plugin validate`'s `value-types` check walks every part a component type's factory declares, through the
  host's containers to each leaf, and fails a part no host could write — `part 0 (java.util.List<p.Step>)
  holds p.Step, which no loaded plugin declares`. The fresh-value round trip alone passed a type whose fresh
  value held empty lists, and the first filled one was a value Studio silently could not write.

- `plugin validate`'s `managed` check judges an open set's element type (`openSet(id).of(E.class)`): a class
  no loaded plugin declares fails, since no host could write a constant of it.

- A `--studio-api` release moves Studio's `CONTRACT_FALLBACK_VERSION` to the contract tag it cuts, as
  `--sdk` moves `SDK_FALLBACK_VERSION`, and the fallback gate refuses a Studio release whose constant names
  no published contract tag.

- Built against `botmaker-studio-api` 0.4.0 and `botmaker-plugin-host` 0.2.2: `plugin validate` reads a palette
  with no `@Palette.order`, which that contract release deleted.

## [0.1.4] — 2026-10-05

No source changes since v0.1.3; re-released for updated upstream pins.

### Changed

- A release of `--sdk` or `--plugin-basics` opens a pull request on `botmaker-plugin-registry` moving that
  plugin's `verifiedVersion` to the new tag, and the registry's gate runs over it there. Studio installs a
  ticked plugin at that version, and nothing moved it after `plugin publish`, so New Project offered SDK
  v1.1.7 and basics v0.0.1. A pull request that cannot be opened warns; the release is not failed.

- `plugin validate`'s `value-types` check walks every part a component type's factory declares, through the
  host's containers to each leaf, and fails a part no host could write — `part 0 (java.util.List<p.Step>)
  holds p.Step, which no loaded plugin declares`. The fresh-value round trip alone passed a type whose fresh
  value held empty lists, and the first filled one was a value Studio silently could not write.

- `plugin validate`'s `managed` check judges an open set's element type (`openSet(id).of(E.class)`): a class
  no loaded plugin declares fails, since no host could write a constant of it.

- A `--studio-api` release moves Studio's `CONTRACT_FALLBACK_VERSION` to the contract tag it cuts, as
  `--sdk` moves `SDK_FALLBACK_VERSION`, and the fallback gate refuses a Studio release whose constant names
  no published contract tag.

- Built against `botmaker-studio-api` 0.4.0 and `botmaker-plugin-host` 0.2.2: `plugin validate` reads a palette
  with no `@Palette.order`, which that contract release deleted.

## [0.1.3] — 2026-10-05

### Changed

- A release of `--sdk` or `--plugin-basics` opens a pull request on `botmaker-plugin-registry` moving that
  plugin's `verifiedVersion` to the new tag, and the registry's gate runs over it there. Studio installs a
  ticked plugin at that version, and nothing moved it after `plugin publish`, so New Project offered SDK
  v1.1.7 and basics v0.0.1. A pull request that cannot be opened warns; the release is not failed.

- `plugin validate`'s `value-types` check walks every part a component type's factory declares, through the
  host's containers to each leaf, and fails a part no host could write — `part 0 (java.util.List<p.Step>)
  holds p.Step, which no loaded plugin declares`. The fresh-value round trip alone passed a type whose fresh
  value held empty lists, and the first filled one was a value Studio silently could not write.

- `plugin validate`'s `managed` check judges an open set's element type (`openSet(id).of(E.class)`): a class
  no loaded plugin declares fails, since no host could write a constant of it.

- A `--studio-api` release moves Studio's `CONTRACT_FALLBACK_VERSION` to the contract tag it cuts, as
  `--sdk` moves `SDK_FALLBACK_VERSION`, and the fallback gate refuses a Studio release whose constant names
  no published contract tag.

- Built against `botmaker-studio-api` 0.4.0 and `botmaker-plugin-host` 0.2.2: `plugin validate` reads a palette
  with no `@Palette.order`, which that contract release deleted.

## [0.1.2] — 2026-10-01

### Changed

- Built against `botmaker-studio-api` 0.4.0 and `botmaker-plugin-host` 0.2.2: `plugin validate` reads a palette
  with no `@Palette.order`, which that contract release deleted.

## [0.1.1] — 2026-09-29

### Changed

- **`contract-links` says which side is behind**: *built for an older Studio (contract vX)*, *built for a newer
  Studio*, or *built for a different Studio* when the plugin's jar names no contract tag.
- **An archetype release moves the versions a generated plugin pins** (`ArchetypePin`): the descriptor's
  `studioApiVersion` and `toolkitVersion` defaults become the contract and toolkit tags this run cuts, or
  the newest existing ones. A descriptor that lost either key refuses the release.

## [0.1.0] — 2026-09-29

### Added

- **`plugin validate` checks what a plugin links in the contract** (`contract-links`, second): every class,
  field and method a plugin entry references in `com.botmaker.plugin.api`, directly or through its own
  supertypes, must exist in the contract this build carries. A plugin built for a newer Studio fails with the
  members named — *built for a newer Studio: needs `StudioPlugin.newer(…)`* — as a host now refuses it at load.
  The report's id column widens to the longest check id.
- **`plugin validate` checks every managed value** (`managed`): a well-formed id, unique within the plugin, a
  holder that is a simple class name, a value type some loaded plugin declares, and a first value its
  declaration takes apart and puts back unchanged — so every value is one a host can write as
  `public static T id() { return …; }`.
- **`plugin validate` checks every declared type has a picker** (`pickers`): an `EditableType`, or another
  plugin's slot editor that claims it. A type nobody draws fails. Skipped, saying so, where JavaFX is absent.

### Changed

- **A template needs no `botmaker-template.properties`.** `bot new --from` renames the package holding the
  template's `main`, `bot publish --template` refuses a project with no `main` or with two in unrelated
  packages, and `bot new` no longer writes the file. A copy of an older template has it removed.
- Built against contract 0.3.0's `EditableType`; the validator's test plugin declares its type editable.
- **The `managed` check reads the typed `ManagedValue<T>`**: its `type()` is a class, so "not a class" can no
  longer happen and is not checked.
- **A release library command stops when its thread is interrupted.** The command and the processes it
  started are killed, the answer is exit 130 (`Proc.INTERRUPTED`), and an interrupted thread starts no further
  command. The dashboard's Cancel buttons rely on this to stop a preview or a clean-room resolve at once.

## [0.0.23] — 2026-09-27

### Fixed

- **`value-types` accepts a varargs factory's repeated tail.** A component type written through a varargs
  factory (the SDK's `Combo.of(Key...)`) takes its fresh value apart into any number of its last part; the check
  wanted exactly one per declared kind, so `botmaker plugin validate botmaker-sdk` — and the release's SDK gate —
  refused Ctrl+S's two keys. Each extra part is now checked against the last kind, as the host's grammar reads it.

No source changes since v0.0.22; re-released for updated upstream pins.

No source changes since v0.0.21; re-released for updated upstream pins.

### Changed

- **`plugin validate` asks an editor about a slot by class** (contract 0.3.0): the stub slot is a
  `String` in a call the validator could not resolve, so a call-site editor must decline it without
  throwing. A `SlotEditor.calls` naming a method its class does not declare throws while the plugin builds
  its editors, and the validator reports that as the plugin's failure.

- **A template's SDK pin is the `botmaker.sdk.version` property.** `TemplatePin` rewrites
  `<botmaker.sdk.version>` instead of the dependency's `<version>`, so the umbrella's `templates` profile can
  build the template against the reactor SDK with `-Dbotmaker.sdk.version=0.0.0-SNAPSHOT` on every commit.

- **A release that moves a template's pin no longer compiles the template at the old pin.** When one run
  cuts both the SDK and `botmaker-gamebot`, the decide pass says the pin moves and leaves the compile to
  `TemplateGate.afterBump`, which runs before the template is tagged. A template migrated ahead of its SDK,
  as the gamebot is to SDK 2.0.0, was otherwise refused by the release that fixes it.

- **`validate` checks each component type's `factory()`**: it is public, its parameters match
  `componentTypes()` (the receiver excluded for an instance method, a varargs tail allowed), and the type is
  assignable to what it returns. A mismatch is a `types` problem naming the executable.
- **`validate` has a `records` check.** Every `@Records` method of the plugin must be `public static` with
  no parameter a recording cannot fill — asked through `botmaker-plugin-host`'s `Recordings`, the code Studio
  records with. Skipped on a host with no JavaFX when the plugin's types cannot be linked.
- **The validator's stub contexts follow the contract**: no `setSource` or `enclosingCall`, which a plugin
  can no longer call.
- **`validate` judges the palette the host discovers.** A plugin whose `catalog()` is the empty default is
  checked against every `@Palette` class in its jar (`botmaker-plugin-host`'s `Palettes`), exactly the
  palette Studio will show; a hand-built catalog is checked as before.
- **`ArchetypeSkeletonTest` walks the skeleton instead of listing one directory.** The archetype now ships
  the standard `api/` / `plugin/` tree, and a flat `Files.list` would have compiled none of it.

### Added

- **`--gamebot`: the worked bot is released like every other module.** `botmaker-gamebot` is the template
  *New project from a template* copies, and it was the one published thing the release did not touch — its
  pom pinned an SDK by hand, so it went stale silently. It is `Module.GAMEBOT` now, last in the flag list and
  last in both `Order.DECIDE` and `Order.TAG`, because its pom pins tags the same run is cutting.
  `TemplatePin` moves that pin to the SDK the run just cut, which is `Fallback.bump` for the other bot pom
  this project owns. Forced by nothing: a small SDK patch must not demand a template version.
- **`TemplateGate`: the templates are compiled before anything is tagged.** `mvn -B -q compile` on each
  template whenever the release cuts the SDK **or** a template — which is what a forcing edge would
  otherwise have been, since an SDK release is exactly the moment an untouched template can stop compiling.
  A pin comparison would have caught neither of the two failures on 2026-09-21: source migrated past its own
  pin, and a toolkit declared beside the SDK that brings it. The gate is asked of a *directory*, so
  `botmaker-base` is covered too — it has no pin to move and no flag, and it can still stop compiling.

### Changed

- **`value-types` checks what a plugin declares, not which strings it claims.** The contract's value
  vocabulary is gone, so the check asks `types()` and `componentTypes()` instead: every `PluginType` answers
  a class and a fresh value of it (or, per the contract, a null `fresh()` beside a `freshCall()` that is a
  public static method with no parameters returning the type — any other shape is a failure naming it), no class
  is declared by two plugins on the classpath — the host's own composition rule — and every component type
  gives the same components back from `build(components(fresh()))`. That last one is a real check the id
  comparison could never make. The check's id is still `value-types`; the constant is `Check.TYPES`. A host
  with no JavaFX that cannot link a plugin's types reports a skip rather than a failure. Run against the SDK
  working copy it reports 23 types across the SDK and plugin-basics, 9 of them round-tripped.
- **`pom-scopes` accepts a `compile` contract.** `@Param` and `@Managed` moved into `botmaker-studio-api`,
  so the SDK — the plugin a bot compiles against — declares it at `compile` to hand it on. The refusal
  guarded against a second `Class` object, which `PluginLoader`'s parent-first rule for
  `com.botmaker.plugin.api.**` already makes impossible. Any scope but `provided` or `compile` still fails.
- **The archetype's skeleton is compiled whole.** `ArchetypeSkeletonTest` copies every source the archetype
  ships rather than a list of two, compiles the skeleton's own `ExamplePluginTest` too, and asserts its one
  type round-trips.
- **`PluginValidatorTest`'s fixtures fail when they stop compiling.** They were compiled under
  `assumeTrue`, so a fixture that drifted from the contract skipped every test that used it and reported
  green.
- **Value type ids are removed everywhere they were a claim.** `PluginSubject.claimedValueTypeIds`,
  `Registry.claimedValueTypeIds`, `Bundled.valueTypeIds`, the third argument of
  `Subjects.fromCoordinate`/`fromCoordinates`, and `RegistryEntry.valueTypeIds`. A type is its class now,
  named by its own package. An entry file that still carries the field reads as before; the generated index
  stops carrying it, and nothing rewrites the file.
- **`PluginSubject.pinnedVersion` is removed**: it was the argument to `catalog(pin)`, and the contract's
  `catalog()` takes none.
- **What a module is exempt from is asked of the module, never by naming it**, and a template answers no to
  four things the repository genuinely lacks: `onJitpack()` (nobody resolves a template), `hasChangelog()`
  (there is no `CHANGELOG.md`), and both CI gates (there is no `.github/workflows`). New
  `Module.commitsOnRelease()`: the release commit was derived from `hasChangelog()`, which was true for
  everything that had something to commit until a module arrived with no changelog and a pom pin to rewrite.
- **A template's release-log row says `n/a` in all three columns.** `VerifyPass` skips the Actions poll for
  it: `no run on <tag>` is the failure that column exists to catch, and for a repository with no workflows it
  would be the only answer it could ever give.
- `Plan.LABEL` is package-private with a test asserting it is total. A module missing from it printed
  `null: 0.3.0 -> v0.3.0` in the plan block — a defect only the next new module would have found.

## [0.0.22] — 2026-09-26

No source changes since v0.0.21; re-released for updated upstream pins.

### Changed

- **`plugin validate` asks an editor about a slot by class** (contract 0.3.0): the stub slot is a
  `String` in a call the validator could not resolve, so a call-site editor must decline it without
  throwing. A `SlotEditor.calls` naming a method its class does not declare throws while the plugin builds
  its editors, and the validator reports that as the plugin's failure.

- **A template's SDK pin is the `botmaker.sdk.version` property.** `TemplatePin` rewrites
  `<botmaker.sdk.version>` instead of the dependency's `<version>`, so the umbrella's `templates` profile can
  build the template against the reactor SDK with `-Dbotmaker.sdk.version=0.0.0-SNAPSHOT` on every commit.

- **A release that moves a template's pin no longer compiles the template at the old pin.** When one run
  cuts both the SDK and `botmaker-gamebot`, the decide pass says the pin moves and leaves the compile to
  `TemplateGate.afterBump`, which runs before the template is tagged. A template migrated ahead of its SDK,
  as the gamebot is to SDK 2.0.0, was otherwise refused by the release that fixes it.

- **`validate` checks each component type's `factory()`**: it is public, its parameters match
  `componentTypes()` (the receiver excluded for an instance method, a varargs tail allowed), and the type is
  assignable to what it returns. A mismatch is a `types` problem naming the executable.
- **`validate` has a `records` check.** Every `@Records` method of the plugin must be `public static` with
  no parameter a recording cannot fill — asked through `botmaker-plugin-host`'s `Recordings`, the code Studio
  records with. Skipped on a host with no JavaFX when the plugin's types cannot be linked.
- **The validator's stub contexts follow the contract**: no `setSource` or `enclosingCall`, which a plugin
  can no longer call.
- **`validate` judges the palette the host discovers.** A plugin whose `catalog()` is the empty default is
  checked against every `@Palette` class in its jar (`botmaker-plugin-host`'s `Palettes`), exactly the
  palette Studio will show; a hand-built catalog is checked as before.
- **`ArchetypeSkeletonTest` walks the skeleton instead of listing one directory.** The archetype now ships
  the standard `api/` / `plugin/` tree, and a flat `Files.list` would have compiled none of it.

### Added

- **`--gamebot`: the worked bot is released like every other module.** `botmaker-gamebot` is the template
  *New project from a template* copies, and it was the one published thing the release did not touch — its
  pom pinned an SDK by hand, so it went stale silently. It is `Module.GAMEBOT` now, last in the flag list and
  last in both `Order.DECIDE` and `Order.TAG`, because its pom pins tags the same run is cutting.
  `TemplatePin` moves that pin to the SDK the run just cut, which is `Fallback.bump` for the other bot pom
  this project owns. Forced by nothing: a small SDK patch must not demand a template version.
- **`TemplateGate`: the templates are compiled before anything is tagged.** `mvn -B -q compile` on each
  template whenever the release cuts the SDK **or** a template — which is what a forcing edge would
  otherwise have been, since an SDK release is exactly the moment an untouched template can stop compiling.
  A pin comparison would have caught neither of the two failures on 2026-09-21: source migrated past its own
  pin, and a toolkit declared beside the SDK that brings it. The gate is asked of a *directory*, so
  `botmaker-base` is covered too — it has no pin to move and no flag, and it can still stop compiling.

### Changed

- **`value-types` checks what a plugin declares, not which strings it claims.** The contract's value
  vocabulary is gone, so the check asks `types()` and `componentTypes()` instead: every `PluginType` answers
  a class and a fresh value of it (or, per the contract, a null `fresh()` beside a `freshCall()` that is a
  public static method with no parameters returning the type — any other shape is a failure naming it), no class
  is declared by two plugins on the classpath — the host's own composition rule — and every component type
  gives the same components back from `build(components(fresh()))`. That last one is a real check the id
  comparison could never make. The check's id is still `value-types`; the constant is `Check.TYPES`. A host
  with no JavaFX that cannot link a plugin's types reports a skip rather than a failure. Run against the SDK
  working copy it reports 23 types across the SDK and plugin-basics, 9 of them round-tripped.
- **`pom-scopes` accepts a `compile` contract.** `@Param` and `@Managed` moved into `botmaker-studio-api`,
  so the SDK — the plugin a bot compiles against — declares it at `compile` to hand it on. The refusal
  guarded against a second `Class` object, which `PluginLoader`'s parent-first rule for
  `com.botmaker.plugin.api.**` already makes impossible. Any scope but `provided` or `compile` still fails.
- **The archetype's skeleton is compiled whole.** `ArchetypeSkeletonTest` copies every source the archetype
  ships rather than a list of two, compiles the skeleton's own `ExamplePluginTest` too, and asserts its one
  type round-trips.
- **`PluginValidatorTest`'s fixtures fail when they stop compiling.** They were compiled under
  `assumeTrue`, so a fixture that drifted from the contract skipped every test that used it and reported
  green.
- **Value type ids are removed everywhere they were a claim.** `PluginSubject.claimedValueTypeIds`,
  `Registry.claimedValueTypeIds`, `Bundled.valueTypeIds`, the third argument of
  `Subjects.fromCoordinate`/`fromCoordinates`, and `RegistryEntry.valueTypeIds`. A type is its class now,
  named by its own package. An entry file that still carries the field reads as before; the generated index
  stops carrying it, and nothing rewrites the file.
- **`PluginSubject.pinnedVersion` is removed**: it was the argument to `catalog(pin)`, and the contract's
  `catalog()` takes none.
- **What a module is exempt from is asked of the module, never by naming it**, and a template answers no to
  four things the repository genuinely lacks: `onJitpack()` (nobody resolves a template), `hasChangelog()`
  (there is no `CHANGELOG.md`), and both CI gates (there is no `.github/workflows`). New
  `Module.commitsOnRelease()`: the release commit was derived from `hasChangelog()`, which was true for
  everything that had something to commit until a module arrived with no changelog and a pom pin to rewrite.
- **A template's release-log row says `n/a` in all three columns.** `VerifyPass` skips the Actions poll for
  it: `no run on <tag>` is the failure that column exists to catch, and for a repository with no workflows it
  would be the only answer it could ever give.
- `Plan.LABEL` is package-private with a test asserting it is total. A module missing from it printed
  `null: 0.3.0 -> v0.3.0` in the plan block — a defect only the next new module would have found.

## [0.0.21] — 2026-09-23

### Changed

- **A release that moves a template's pin no longer compiles the template at the old pin.** When one run
  cuts both the SDK and `botmaker-gamebot`, the decide pass says the pin moves and leaves the compile to
  `TemplateGate.afterBump`, which runs before the template is tagged. A template migrated ahead of its SDK,
  as the gamebot is to SDK 2.0.0, was otherwise refused by the release that fixes it.

- **`validate` checks each component type's `factory()`**: it is public, its parameters match
  `componentTypes()` (the receiver excluded for an instance method, a varargs tail allowed), and the type is
  assignable to what it returns. A mismatch is a `types` problem naming the executable.
- **`validate` has a `records` check.** Every `@Records` method of the plugin must be `public static` with
  no parameter a recording cannot fill — asked through `botmaker-plugin-host`'s `Recordings`, the code Studio
  records with. Skipped on a host with no JavaFX when the plugin's types cannot be linked.
- **The validator's stub contexts follow the contract**: no `setSource` or `enclosingCall`, which a plugin
  can no longer call.
- **`validate` judges the palette the host discovers.** A plugin whose `catalog()` is the empty default is
  checked against every `@Palette` class in its jar (`botmaker-plugin-host`'s `Palettes`), exactly the
  palette Studio will show; a hand-built catalog is checked as before.
- **`ArchetypeSkeletonTest` walks the skeleton instead of listing one directory.** The archetype now ships
  the standard `api/` / `plugin/` tree, and a flat `Files.list` would have compiled none of it.

### Added

- **`--gamebot`: the worked bot is released like every other module.** `botmaker-gamebot` is the template
  *New project from a template* copies, and it was the one published thing the release did not touch — its
  pom pinned an SDK by hand, so it went stale silently. It is `Module.GAMEBOT` now, last in the flag list and
  last in both `Order.DECIDE` and `Order.TAG`, because its pom pins tags the same run is cutting.
  `TemplatePin` moves that pin to the SDK the run just cut, which is `Fallback.bump` for the other bot pom
  this project owns. Forced by nothing: a small SDK patch must not demand a template version.
- **`TemplateGate`: the templates are compiled before anything is tagged.** `mvn -B -q compile` on each
  template whenever the release cuts the SDK **or** a template — which is what a forcing edge would
  otherwise have been, since an SDK release is exactly the moment an untouched template can stop compiling.
  A pin comparison would have caught neither of the two failures on 2026-09-21: source migrated past its own
  pin, and a toolkit declared beside the SDK that brings it. The gate is asked of a *directory*, so
  `botmaker-base` is covered too — it has no pin to move and no flag, and it can still stop compiling.

### Changed

- **`value-types` checks what a plugin declares, not which strings it claims.** The contract's value
  vocabulary is gone, so the check asks `types()` and `componentTypes()` instead: every `PluginType` answers
  a class and a fresh value of it (or, per the contract, a null `fresh()` beside a `freshCall()` that is a
  public static method with no parameters returning the type — any other shape is a failure naming it), no class
  is declared by two plugins on the classpath — the host's own composition rule — and every component type
  gives the same components back from `build(components(fresh()))`. That last one is a real check the id
  comparison could never make. The check's id is still `value-types`; the constant is `Check.TYPES`. A host
  with no JavaFX that cannot link a plugin's types reports a skip rather than a failure. Run against the SDK
  working copy it reports 23 types across the SDK and plugin-basics, 9 of them round-tripped.
- **`pom-scopes` accepts a `compile` contract.** `@Param` and `@Managed` moved into `botmaker-studio-api`,
  so the SDK — the plugin a bot compiles against — declares it at `compile` to hand it on. The refusal
  guarded against a second `Class` object, which `PluginLoader`'s parent-first rule for
  `com.botmaker.plugin.api.**` already makes impossible. Any scope but `provided` or `compile` still fails.
- **The archetype's skeleton is compiled whole.** `ArchetypeSkeletonTest` copies every source the archetype
  ships rather than a list of two, compiles the skeleton's own `ExamplePluginTest` too, and asserts its one
  type round-trips.
- **`PluginValidatorTest`'s fixtures fail when they stop compiling.** They were compiled under
  `assumeTrue`, so a fixture that drifted from the contract skipped every test that used it and reported
  green.
- **Value type ids are removed everywhere they were a claim.** `PluginSubject.claimedValueTypeIds`,
  `Registry.claimedValueTypeIds`, `Bundled.valueTypeIds`, the third argument of
  `Subjects.fromCoordinate`/`fromCoordinates`, and `RegistryEntry.valueTypeIds`. A type is its class now,
  named by its own package. An entry file that still carries the field reads as before; the generated index
  stops carrying it, and nothing rewrites the file.
- **`PluginSubject.pinnedVersion` is removed**: it was the argument to `catalog(pin)`, and the contract's
  `catalog()` takes none.
- **What a module is exempt from is asked of the module, never by naming it**, and a template answers no to
  four things the repository genuinely lacks: `onJitpack()` (nobody resolves a template), `hasChangelog()`
  (there is no `CHANGELOG.md`), and both CI gates (there is no `.github/workflows`). New
  `Module.commitsOnRelease()`: the release commit was derived from `hasChangelog()`, which was true for
  everything that had something to commit until a module arrived with no changelog and a pom pin to rewrite.
- **A template's release-log row says `n/a` in all three columns.** `VerifyPass` skips the Actions poll for
  it: `no run on <tag>` is the failure that column exists to catch, and for a repository with no workflows it
  would be the only answer it could ever give.
- `Plan.LABEL` is package-private with a test asserting it is total. A module missing from it printed
  `null: 0.3.0 -> v0.3.0` in the plan block — a defect only the next new module would have found.

## [0.0.20] — 2026-09-21

### Changed

- **Recompiled against the contract's new packages** — the validator and its stub contexts import
  `com.botmaker.plugin.api.slot`, `.parameters`, `.toolbar` and `.source` now. Imports only; every check
  behaves exactly as it did. See `botmaker-studio-api`'s changelog for the old → new table.

## [0.0.19] — 2026-09-21

### Fixed

- **The SDK plugin gate rebuilds the jar it validates with, every run.** `SdkGates.sdkPlugin` runs the CLI's
  shaded jar as the host, and `PluginLoader` is parent-first for `com.botmaker.plugin.api.**` — so that jar
  *is* the contract the SDK is linked against. It used to build the jar only when none was there, and a jar
  left in `target` by an earlier build pinned the gate to an older contract: a two-day-old one still carrying
  `ValueShape` failed `value-types` with `NoClassDefFoundError: …/ValueContainer`, a refusal that read as a
  defect in the SDK and was a defect in the gate's own tooling. `release.sh` rebuilds on every run and never
  showed this; the dashboard calls this library in-process and did. The build is now the reactor form
  `mvn -pl botmaker-cli -am package -DskipTests` from the umbrella, the same line `release.sh` uses, so
  studio-api and plugin-host come from the checkout rather than from `~/.m2`.

### Changed

- **`botmaker plugin validate` offers an editor's predicate a Java expression, not a stored value.** The
  contract's `ValueContext` now carries the Java a value is written as, so `StubContexts` hands over
  `"440"` where it used to hand over `440`. A plugin whose predicate reads the value's *text* to decide
  whether to claim it — rare, and always discouraged — sees the quoted form.

### Added

- **The release log links each Actions verdict to the run behind it.** The poll now picks one run per tag —
  the failing one if there is one, else one still going, else the newest — and the log's Actions cell
  becomes `[success (2)](https://…/actions/runs/…)`. A release read months later is one click from the run,
  instead of a repository's run list to filter by hand. A cell with no link is still read as a verdict, so
  every log written before this keeps working.

- **The release log records where the minutes went.** A `## Timing` section under the table gives each
  module's own turn in the chain, then the verify pass and the whole run, and the terminal ends with the
  same two numbers. A module that threw is timed too: how long it ran before it failed is the first thing
  asked about a release that stopped, and it used to vanish with the terminal.
- **`--status` keeps those timings.** It rewrites the whole file, and re-rendering a log it did not produce
  must not delete a measurement it was in no position to take.

**Not a column.** `botmaker-dashboard`'s own reader takes a release row of exactly six or seven cells and
drops anything else, so an eighth column would make every installed dashboard draw a release with no lanes
at all. A section is invisible to a parser that has never heard of it, and the release table is unchanged.

### Changed

- **The package page looks like the rest of the project, and its commands copy.** The stylesheet and the
  copy button now come from `botmakerdev.github.io/assets/`, the organization's front page — the same
  origin this site is served from, so nothing new has to stay up for it — instead of a `<style>` block that
  existed in four identical copies. The page also links to that front page, where one command installs
  every BotMaker tool at once. The published repository, the `.repo` file and the key are untouched.
- **The release waits on JitPack only where a later build resolves the artifact.** A wait exists because a
  downstream JitPack build started while its upstream is still building fails, and the failure is cached
  for that tag. So a module is waited on only when something tagged after it in the same release is itself
  built by JitPack and pins it. A full release drops three waits of nine — `plugin-archetype` (nothing pins
  it), `cli` (the dashboard builds it from source) and `sdk` (nothing after it resolves it) — and says so:
  `not waiting on botmaker-sdk:v1.1.12 — nothing in this release resolves it from JitPack`. The rule is read
  off the tag order and the `.deps.env` pins (`Waits.owed`), never kept as a list. The verify pass still
  resolves all nine, and `--no-wait-jitpack` still turns every wait off.
- **The verify pass checks four modules at once.** After the last tag, each row's clean-room resolve and
  Actions poll ran one module after the other, though no row depends on another. `VerifyPass` runs them on
  a pool of four — each resolve is a real `mvn` downloading ~120 MB, so not nine — and prints each module's
  lines together, in tag order, as soon as that module and every module before it are done. A check that
  throws becomes that row's Actions cell; it never stops the log from being written. `--status` and the
  dashboard's re-poll use the same pass: a 14-module re-poll takes 1m41s including the jar rebuild.

## [0.0.18] — 2026-09-19

### Added

- **The release log records where the minutes went.** A `## Timing` section under the table gives each
  module's own turn in the chain, then the verify pass and the whole run, and the terminal ends with the
  same two numbers. A module that threw is timed too: how long it ran before it failed is the first thing
  asked about a release that stopped, and it used to vanish with the terminal.
- **`--status` keeps those timings.** It rewrites the whole file, and re-rendering a log it did not produce
  must not delete a measurement it was in no position to take.

**Not a column.** `botmaker-dashboard`'s own reader takes a release row of exactly six or seven cells and
drops anything else, so an eighth column would make every installed dashboard draw a release with no lanes
at all. A section is invisible to a parser that has never heard of it, and the release table is unchanged.

### Changed

- **The package page looks like the rest of the project, and its commands copy.** The stylesheet and the
  copy button now come from `botmakerdev.github.io/assets/`, the organization's front page — the same
  origin this site is served from, so nothing new has to stay up for it — instead of a `<style>` block that
  existed in four identical copies. The page also links to that front page, where one command installs
  every BotMaker tool at once. The published repository, the `.repo` file and the key are untouched.
- **The release waits on JitPack only where a later build resolves the artifact.** A wait exists because a
  downstream JitPack build started while its upstream is still building fails, and the failure is cached
  for that tag. So a module is waited on only when something tagged after it in the same release is itself
  built by JitPack and pins it. A full release drops three waits of nine — `plugin-archetype` (nothing pins
  it), `cli` (the dashboard builds it from source) and `sdk` (nothing after it resolves it) — and says so:
  `not waiting on botmaker-sdk:v1.1.12 — nothing in this release resolves it from JitPack`. The rule is read
  off the tag order and the `.deps.env` pins (`Waits.owed`), never kept as a list. The verify pass still
  resolves all nine, and `--no-wait-jitpack` still turns every wait off.
- **The verify pass checks four modules at once.** After the last tag, each row's clean-room resolve and
  Actions poll ran one module after the other, though no row depends on another. `VerifyPass` runs them on
  a pool of four — each resolve is a real `mvn` downloading ~120 MB, so not nine — and prints each module's
  lines together, in tag order, as soon as that module and every module before it are done. A check that
  throws becomes that row's Actions cell; it never stops the log from being written. `--status` and the
  dashboard's re-poll use the same pass: a 14-module re-poll takes 1m41s including the jar rebuild.

## [0.0.17] — 2026-09-19

### Changed

- **Releases, publishing and CI name the `BotMakerDev` organization.** `botmaker plugin publish` opens its
  pull request on `BotMakerDev/botmaker-plugin-registry`, `botmaker bot publish` on
  `BotMakerDev/botmaker-gallery`, the gallery gate reads both from there, and the release's Actions and CI
  checks ask about `BotMakerDev/<module>`. JReleaser publishes each GitHub Release there, and the jbang alias
  on the repository page is `botmaker@BotMakerDev`, in `jbang-catalog.json` as well as on the page.
  `README.md`'s install snippets take the dnf/apt repository from `botmakerdev.github.io/botmaker-cli`.
- **Maven coordinates did not move.** Artifacts are still `com.github.LiQiyeDev:<module>`, and the JitPack
  wait, build trigger and clean-room check keep using that coordinate (`CleanRoom.COORDINATE_OWNER`).
  Maven treats the two spellings as unrelated artifacts, so moving the coordinate would put two copies of
  shared into any bot that ended up with both.

## [0.0.16] — 2026-09-18

### Fixed

- **A failed run's excerpt in the release record names the actual failure.** A Java exception line
  (`java.io.IOException: Server returned HTTP response code: 504 …`, and any `Caused by:`) is now quoted,
  where before no line of it was. The command quoted before a runner error is now always one from the same
  action: botmaker-session v0.0.15's record showed a `tar` an earlier action had run, as if it had failed.

## [0.0.15] — 2026-09-18

### Changed

- **The packaging and Pages jobs run on the Node 24 action majors** (`checkout@v7`, `setup-java@v6`,
  `upload-artifact@v7`, `download-artifact@v8`, `configure-pages@v6`, `upload-pages-artifact@v5`,
  `deploy-pages@v5`). GitHub was forcing the Node 20 versions onto Node 24 and `setup-java@v4` no longer
  receives updates. No input changed; `download-artifact@v8` now fails a download whose digest does not
  match, which is the verdict the rpm and the deb want.

### Fixed

- **A failed run whose log has no `[ERROR]` line still gets an excerpt in the release log.** Two shapes
  from the 2026-09-17 release said nothing but a URL: a Node action dying inside itself (`Error: The
  process '…/sdkmanager' failed with exit code 1`, botmaker-remote) and a job refused before any step ran
  (`Tag "v0.0.1" is not allowed to deploy to github-pages due to environment protection rules`,
  botmaker-remote-server) — the second has no log at all, only a failure annotation. `Actions` keeps
  `Error:` lines and, when the log yields nothing, reads the failed jobs' annotations.
- **A tag whose workflow has not started yet no longer reads as a failed release.** The chain polls
  seconds after the push, GitHub takes a moment to register a tag-triggered run, and the empty answer was
  written to the log as `no run on <tag>` — which is *broken*, with no error text behind it, so the
  dashboard drew a red lane for a module whose CI then passed (both botmaker-remote-server tags,
  2026-09-17). `Actions.poll` now asks again every 5 s for up to 60 s before believing an empty answer.
  Nothing else waits: a registered run already answers `running (n of m)`, which is pending.

## [0.0.14] — 2026-09-17

### Fixed

- **The registry gate refused a plugin that depends on a plugin.** Resolving one coordinate puts every
  plugin it depends on on the same classpath (`botmaker-sdk` brings `botmaker-plugin-basics`), and
  `ServiceLoader` finds them all — so the SDK's entry was refused for plugin-basics' id and its nine value
  type ids, with a message telling the author to rename types that are not theirs. The entry's filename is
  the id claim, so a gate run now says which plugin the entry is **about** (`PluginSubject.about`, and
  `judges` in the `id` and `value-types` checks). A depended-on plugin is still loaded, still reported by
  `loads`, and still merged for in-build collision detection; it is no longer judged.

### Added

- **`--dashboard`** (`Module.DASHBOARD`): the operator's window joins the release as a Linux package
  (rpm + deb from its own `package` job). Last in both orders, like Studio: its package job checks out
  `botmaker-shared`, `botmaker-cli` and the cli's two pins at the refs in its `.deps.env` (`CLI_TAG` is a
  new key, and `CiDepsGate` now maps the `cli` property). **`--cli` forces `--dashboard`** — the Release
  tab calls this library in-process, so an installed dashboard decides by the cli it was built with.

- **`--remote-server` and `--remote`** (`Module.REMOTE_SERVER`, `Module.REMOTE`): the phone terminal
  server and its app join the release. The app is the pilot's case — an APK with no changelog, tagged
  before the JitPack chain; the server is a jar with a changelog that JitPack never builds, tagged after
  the cli. Neither pins nor forces anything. The per-module exemptions (`ChangelogGate.exempt`,
  `ReleaseLog.onJitpack`, the gate plan) now read `Module.mavenBuild/onJitpack/hasChangelog` instead of
  naming the pilot and Studio.
- **The gallery's gate, catalog and auto-merge policy** (`com.botmaker.cli.gallery`). The gallery lists bots
  automatically now: a pull request that passes `GalleryGate` is merged by the gallery's own CI, subject to
  `ListingPolicy` (at most 3 new listings per author per 24 hours; updating your own listing never counts).
  Such a bot is listed as **Community**. A bot is **Vetted** when a maintainer writes
  `vetted/<owner>-<repo>.json`, which pins one release.
- `GalleryGate` refuses:
  - edits to the generated files;
  - `vetted/` changes by anyone but a maintainer;
  - a filename that is not the entry's `owner-repo`;
  - a schema newer than this gate;
  - a change or delisting of someone else's listing, checked against the **base** copy;
  - a repository with no release, or whose release archive does not download.

  A new entry for a repository the author is not, and a `requires` naming an unregistered plugin, are
  warnings.
- `CatalogBuilder` writes `catalog.json` (every listing with its tier, `schemaVersion: 2`) and
  `index.json`. The legacy file holds **vetted listings only**, in the old shape, so a Studio that cannot show
  a tier never shows an unvetted bot.
- Gallery entries carry `schemaVersion` (2). A file without one is version 1 and is read unchanged; nothing
  is rewritten to migrate. `launchTargets` is now carried rather than dropped, and `requires` names the
  plugins a bot's pom declares, by registry id.

### Changed

- **`bot publish`** writes a version 2 entry with `requires`, runs the gallery's own entry checks before
  opening the pull request, and says which tier the bot lands in.

## [0.0.13] — 2026-09-16

### Added

- **A release refuses a module whose CI is red on `main`** (`CiGate`). The newest finished `ci.yml` run on
  `main` must not be a failure or cancelled. A run still going, no `gh`, or no run is reported and does not
  refuse. `--force` overrides. `botmaker-plugin-host v0.1.0` was tagged on 2026-09-16 while its `main` had
  been red for ten days, and its tag failed the same test.
- **The Actions error in a release log says what failed**, not only where: the first `[ERROR]` and
  `##[error]` lines of each failed run's log, with the command before a runner error.

### Changed

- **Studio is tagged last.** Its package jobs check out every upstream at the tag its `.deps.env` names,
  and those tags used to be pushed after Studio's. Studio v1.1.0 failed exactly that way.
- **The release log is written before the first tag and kept current**, with a new `stage` column. A module
  that throws is recorded as `FAILED` with the step and message, later modules as `not reached`, and the log
  is committed locally with the pointers of the modules that were tagged, as `release (stopped): …`. Logs
  written before this column still read, as whole releases.
- **A failed tag push stops the release.** It was returned and ignored, while every later module pinned the
  tag that was not on origin.
- `--status` leaves a row that was never tagged as it is, rather than polling for a tag that does not exist.

- **`release.sh` is a wrapper over `botmaker release`, so this package is the release rather than a port of
  it.** 2,214 lines of bash to ~230: the decide pass, the gates, the tag order, every `.deps.env`, both
  source edits, the release log and the JitPack verification are reached through the command. What stays in
  the script is the part that is not a decision — the spelling everyone's fingers know, `--ci`'s runner
  preparation (a git identity, the push credential for the other ten repositories, reattaching submodules
  `actions/checkout` left detached), the `BOTMAKER_RELEASE_TOKEN` precondition, and one line of translation:
  no `--dry-run` means `--execute`. The defaults are inverted between the two on purpose — a script whose
  whole purpose is cutting a release should not need a flag to do it, and a command anyone can type should
  not push a tag by accident.

  **The dry-run diff that verified this package is retired with the script, and nothing replaces it.** Both
  sides of that comparison are now the same code. It was run once more immediately before the cutover, as
  `--all --sdk 1.2.0` over the real eleven-repository tree, and agreed on every decided version, skip, gate
  verdict, pin, stamp, source edit and the tag order; `docs/release-port-divergences.md` records that and the
  three differences that survive as deliberate behaviour. What guards the code from here is the property it
  was built on: a preview and a release are one `Release.run` with a different `Runner`, and `Runner` is the
  only class in the package that writes.

### Fixed

- **The release port made two source edits it never made: the japicmp baseline and
  `SDK_FALLBACK_VERSION`.** Both are `sed`s that land inside a module's own release commit, and neither
  existed in `com.botmaker.cli.release` — so a release cut through the library would have produced tags that
  differ from the script's in two ways that matter. `Japicmp` moves `<botmaker.japicmp.baseline>` up to the
  module's newest existing tag, and only ever upwards: left where it was, the baseline stops naming the
  previous release and `ignoreMissingOldVersion` turns never-delete into a gate that reports success and
  checks nothing. `Fallback` moves `MavenService.SDK_FALLBACK_VERSION` during the Studio release whenever
  the same run cuts the SDK — without it every project a freshly released Studio creates pins the
  *previous* SDK, which is what Studio v1.0.34, v1.0.35 and v1.0.36 each shipped.

  It also takes ownership of the constant list `FallbackVersionsGate` used to declare beside it. Two lists
  is how `TOOLKIT_FALLBACK_VERSION` spent months being moved by a release and checked by nothing.

  **Found by re-running the dry-run comparison as `--all --sdk 1.2.0`.** The 2026-09-06 matrix was twelve
  single-module runs, which reach almost none of the per-module write path — and a stdout diff finds a line
  worded differently, never a write nobody makes. `docs/release-port-divergences.md` records it as D11 and
  D12, with the restated test.

- **The changelog stamp no longer rewrites the whole file.** It was `readAllLines` then `join("\n")`, which
  normalises line endings and the final newline of a file the maintainer has been editing all week, and the
  release commit then carries that reformatting as if it were the release's. It is an anchored first-match
  replacement now, like the script's `sed '0,/^## \[Unreleased\]/s//…/'`.

- **A dry run's echoed commands are shell-quoted, and its push pass inspects for real.**
  `commit -am release: studio v1.0.38` echoed as four bare words where it is one argument, and the push pass
  answered `would push <module> if it is ahead of origin` for all eleven rather than reading the ahead-count
  — which is not a side effect, and is the difference between *eleven repositories might be pushed* and
  *these four will*. A dry run's output is read as a script by whoever is checking it.

- **`Runner.replace` refuses a pattern that matches nothing**, where the script's `sed` is silent. That
  silence is how `MIN_SDK_VERSION` went on being `sed`ded for weeks after the constant was deleted: a
  release that believes it moved a pin it did not move is worse than one that stops.

### Changed

- **The umbrella's pointer commit is worded as `release.sh` words it.** `Module.pointerName()` transcribes
  the script's eleven hand-written labels — `toolkit` and `archetype` abbreviated, `plugin-host` and
  `plugin-basics` not — rather than deriving a tidier set, because that inconsistency is in every umbrella
  release commit this project has made and a `git log --grep` over the release history would otherwise split
  in two at the day the port took over.

### Documentation

- **`docs/release-port-divergences.md` — what the release port's dry run still says differently.** The
  package documentation claimed the cutover test passed; running it for the first time found fourteen of
  fourteen flag combinations differ. Every decision, gate verdict and refusal text agrees byte for byte —
  what differs is narration, gate order and echo form, plus one thing that reaches a permanent artifact:
  the umbrella's pointer commit is worded `release: archetype v0.0.5` by `release.sh` and `release:
  plugin-archetype v0.0.5` here. The cutover condition is restated with it, because one divergence is a
  behaviour worth keeping: this package reports every gate where the script stops at the first refusal, so
  an empty stdout diff is unreachable for a refusing run and was never the property worth having.

### Added

- **Two release gates that refuse a shape the forcing rules only ever documented.** `ForcingGate` refuses a
  run that drags in a module nobody named: every "an `--sdk` release forces Studio" in this project rested
  on the operator having typed both flags, because both implementations evaluate a module's `forced` flag
  only for modules already on the command line. `botmaker release --sdk 1.1.6` cut the SDK alone on
  2026-09-05, so the `sed` that moves `MavenService.SDK_FALLBACK_VERSION` never ran and Studio v1.0.37
  shipped pinning the previous SDK. It refuses rather than pulling the module in, because a tag nobody
  named cannot be un-pushed either; the refusal names the flag to add and quotes the edge's own reason.
  `FallbackVersionsGate` is its companion: on a `--studio` release, `SDK_FALLBACK_VERSION` must name a tag
  that exists — that is a pin Studio *writes* into a generated bot's pom, so nothing in any build resolves
  it and no test can see it go wrong. It checks existence, never which version is the right default, and
  exempts a module being cut in the same run.

- **An eighth check, `plugin-deps`: the toolkit must not be `optional`.** `optional` means *not transitive*,
  so the dependency is on the plugin's own classpath — every test passes, the jar builds, and
  `botmaker plugin validate` over a working copy passes — and absent from the classpath a host resolves the
  plugin onto. The host cannot supply one either, so the plugin fails to load and the symptom is an empty
  palette. This project has shipped that exact shape three times. It is separate from `pom-scopes` because
  it is a different word read by a different party: a scope says what this build sees, `optional` says what
  a consumer sees. Not a blanket refusal of every `optional` dependency — the SDK marks the pilot's server
  and QR encoder optional on purpose, so a headless bot links neither — because only toolkit types are
  nameable exclusively from plugin code.

- **`ArchetypeSkeletonTest` — a second plugin, built by the test that needs it.** Every architectural claim
  here rested on one plugin, and that plugin is compiled from the same reactor as the toolkit it uses, so it
  cannot be out of step with anything. The test substitutes the archetype's three placeholders itself,
  compiles the skeleton with `javac` against this JVM's classpath plus the toolkit's classes, loads it
  through `PluginLoader` and runs every `PluginValidator` check over a `PluginSubject.local`. No Maven, no
  network — a test skipped on the machine that would have caught the regression is not a test. **It caught
  one on the day it was written**: `Source.string` had grown a return type and the skeleton no longer
  compiled, so `botmaker plugin new` produced a project that failed on its first build. What it does not
  cover, stated rather than implied: the archetype's own descriptor, since nothing here runs velocity.

- **`editorDependencies` in a registry entry, composed by `plugin publish` and checked by the gate.** What a
  plugin needs on the *editor's* classpath and does not carry into a bot is exactly the set it declares
  `optional` — the one thing resolving the plugin cannot tell a host, since `optional` means *not
  transitive*. `plugin publish` reads that set off the plugin's own pom, so the author writes nothing:
  `org.openjfx` is left out (the loader is parent-first for `javafx.`, so the host's copy is what every
  plugin links), the contract and the toolkit are left out (a bot's pom must declare neither), and a version
  that is an unresolved property is skipped with a warning rather than published as text. `RegistryGate`
  refuses a hand-written entry that gets any of that wrong, because every line in the field becomes a
  `provided` dependency in a stranger's project pom. What it replaces was an `if (isSdk(…))` inside Studio
  over a list written in Studio's own source — the one privilege plugin #1 had, and the one the platform
  exists to refuse. `PluginValidator`'s contract and toolkit coordinates are public now, so the check, the
  publish and the gate spell them once.

- **`com.botmaker.cli.release`, the first slice of `release.sh`'s port.** A library, not a command: the
  release has three callers (a terminal, `release.yml` and `botmaker-dashboard`), CI cannot run a JavaFX
  app, so the owner of these decisions is a package that prints nothing and knows no command line — the
  same shape, and for the same reason, as `com.botmaker.cli.validate`. This slice carries the module
  inventory (`Module`, ten flags derived from the directory names), the `x.y.z` arithmetic (`Version`,
  `Level`) ordered as `sort -V` orders it rather than as text, `latest_version` (`Tags`) and
  `resolve_version` (`VersionSpec`, a typed pair rather than a string every reader re-parses). Refusals
  carry the script's own wording character for character, because each slice ships on its `--dry-run`
  agreeing with the script's, not on being written. **Nothing in it pushes anything**; `release.sh` keeps
  cutting every release until the whole port agrees.
- **Slice 2 — what counts as something to release.** `Relevance` (`is_release_irrelevant`), a deny-list in
  which markdown is never release-relevant at any depth and an unclassified file counts as a change;
  `ChangeKind`, answering `REAL`/`DOCS`/`NONE` rather than a boolean, so a module whose only commits are
  markdown is skipped *with the reason said* instead of reported as unchanged; and `ReleaseDecision`
  (`should_release`), which carries the script's `SKIP_REASON` in its answer instead of a global. Verified
  against the live checkout: the script's own `change_kind`, sourced out of `release.sh`, agrees with the
  Java for all ten modules.
- **Slice 3 — what drags what, and in which order.** `Forcing`, the forced flags as data with **a reason per
  edge** (the script keeps them as an expression with the why in a comment, and a comment cannot be shown to
  the operator asking why a module they did not name is being released); `Order`, holding the decide order
  and the tag order, which differ from each other and from the flag order; and `DepTag`, the ref a
  downstream pins — the version *this run* is cutting whenever there is one, since that tag does not exist
  yet when the `.deps.env` naming it is written. Verified against `release.sh` on the live checkout: the
  forcing sets extracted from its own `decide` lines, the tag order read off its `commit_tag_push` sequence,
  and `dep_tag` for all ten modules all match.
- **Slice 4, first half — the gates that read files.** `GateVerdict` gives a gate four outcomes rather than
  two: a gate that **could not run** (no `mvn`, no `python3`, no `ci.yml`) is `SKIPPED` and does not stop a
  release, and `--force` downgrades a failure to a `FORCED` line that still says it failed — but never
  overrides a gate that could not run. `CiDepsGate` is `check_ci_deps` ported whole (it reads a pom and a
  workflow and answers); `ChangelogGate` is `check_changelog`, which **invokes** each module's own
  `tools/changelog-section.sh` rather than re-reading the file, because that extractor has two readers in two
  repositories and a second implementation is what it exists to prevent. `GatePlan` holds the placement —
  everything in the decide pass, pilot exempt from all three, studio exempt from the JitPack one only.
  Verified against `release.sh` on the live checkout: `check_ci_deps` for all nine modules and
  `check_changelog` at an unreleased `9.9.9` both match line for line, including which three modules have an
  `## [Unreleased]` section and which six do not.

- **Slice 4, second half — the gates that invoke a tool.** `SdkGates` (`check_api_pointers`,
  `check_sdk_plugin`) and `JitpackPluginsGate` with `MavenPrerequisite`. The last of those is the one gate
  whose *implementation* moved instead of being invoked: it was an inline `python3` heredoc with no second
  reader, so porting it copies nothing and drops a dependency on `python3` being installed. It reads each
  pinned plugin's own pom — from `~/.m2` first, Maven Central otherwise — resolves a `${property}`
  prerequisite in that same pom, compares part by part against JitPack's Maven 3.6.1, and reports anything it
  could not read as an **unknown that warns rather than refuses**. Verified against `release.sh` on the live
  checkout: identical for all eight JitPack-built modules, per-module unknown counts included, and both SDK
  gates identical too.

- **Slice 5 — the writes.** `Runner` puts every side effect behind one switch: a dry run takes the same code
  path and echoes `    $ <command>` instead of running it, so the plan on screen is produced by the code that
  performs the release rather than by a second preview implementation. `DepsEnv` writes each module's
  `.deps.env` — **including the `git add`**, whose absence tagged three modules with no `.deps.env` at all on
  2026-09-02 and made every artifact of the new plugin platform unresolvable while the release reported
  success. `Stamp` renames `## [Unreleased]`, idempotently, which is what makes `--all` usable. `CommitTagPush`
  commits, tags and pushes, checking **both** the worktree and the index because a staged first-ever file is
  invisible to `git diff --quiet`. Verified against `release.sh`: `write_deps_env` is byte-identical for all
  six modules that write one, and `stamp_changelog` byte-identical too. **Nothing has pushed anything** — a
  push needs a real `Runner`, and no caller hands it one yet.

- **Slice 6 — the record, and re-reading it.** `CleanRoom` is `resolve_clean_room`: a real
  `dependency:resolve` from a throwaway repository, which is the only check that catches a published pom
  naming a dependency nobody can resolve — a `HEAD` on the `.pom` answers a different question and
  `dependency:tree` exits 0 on the failure. `Actions` is `poll_actions`, the worst verdict of every workflow
  a tag fired, with `skipped` counting as fine and *no run at all* a finding (a tag is finished; nothing more
  will fire). `ReleaseLog` renders `releases/<YYYY-MM-DD-HHMM>.md` whole every time, verdicts `pending`
  because it is written the moment the last tag is pushed rather than after the poll, with errors in full
  under the table rather than squeezed into a cell. `ReleaseStatus` is `--status`, re-polling both columns
  through those same two readers so they cannot disagree about what *ok* means. Verified by re-rendering
  **all eight committed `releases/*.md`** — every table byte-identical, including a seven-module release.

- **`botmaker release` — the third noun, and the port's first caller.** `Plan` is the decide pass:
  specs resolved off each module's own latest tag, the forcing rules applied in dependency order, a skipped
  module's version cleared so everything downstream sees the final answer, then the gates and the tag order.
  `ReleaseCommand` is a command line and nothing else. **It cannot cut a release** — it builds a preview
  `Runner` and has no flag that changes that — because the port is verified by diffing its output against
  `./release.sh --dry-run`'s, and until those diffs are empty the script stays the only thing that pushes a
  tag. `--why` is the one addition, and it is opt-in for exactly that reason: printing the per-edge forcing
  reasons by default would fail the diff on an improvement nobody objects to. **The cutover matrix passes**:
  `--all`, `--all minor`, `--sdk 1.2.0 --studio`, `--cli` and `--all --force` all produce a plan block and a
  decide block identical to the script's.

- **The port is feature-complete.** `Release` runs a whole release — decide, gate, tag in order, write the
  log, verify, record the pointers, push the branches — and there is **one path through it**: `--dry-run` is
  a `Runner`, not a branch, so a preview walks every step and echoes the commands. `Umbrella` adds the
  pointer commit (carrying `releases/` in the same commit) and `push_branch`, umbrella last because its
  commit names submodule commits the remote must already have. `Jitpack` adds the wait between tags, which
  was removed in 2026-08 and put back on 2026-09-05: pinning refs exactly removes the *requirement* that an
  upstream be published first, but *builds on demand* is not *queues and retries*, and a build result is
  cached per tag — so losing the race burns a tag that cannot be reused. **`--execute` is off by default**,
  the inverse of the script, because the port is what is on trial.

### Fixed

- **`release.sh` would have refused every SDK release since 2026-09-05.** `check_sdk_plugin` ran
  `java -jar … validate botmaker-sdk`, and the noun-first command tree made the bare verb a hidden
  `MovedCommand` that prints its replacement and exits 2 — so the gate failed with a message about a command
  line rather than about the SDK. It now runs `plugin validate`. Found by porting the gate.
- **`-Dbotmaker.api.maxVersion` is documented and not passed.** The umbrella's `CLAUDE.md` said
  `check_api_pointers` runs `ApiPointersTest` with it; the property went on 2026-08-27 with the `@Replaces`
  back edge it bounded, and nothing has read it since. The port passes what the script passes and the
  paragraph now says so.
- `PomsTest.a_circular_property_terminates` asserted which of `${a}`/`${b}` survives a two-name property
  cycle. `Map.of`'s iteration order is randomised per JVM, so that is a coin flip; it passed for months and
  failed the first time an unrelated class changed surefire's ordering. It now asserts what the caller is
  actually promised: the call returns, and the survivor is still visibly unresolved.

### Changed

- **The four plugin verbs moved under `botmaker plugin`, and this is a break.** `botmaker new`,
  `validate`, `run` and `publish` are now `botmaker plugin new|validate|run|publish`. They always meant
  *plugin* and said so nowhere — a bot already had to spell its noun (`botmaker bot new`), so the most-typed
  verb in the program belonged to one of the two things a person creates here and `--help` was the only
  place that fact was written down.

  Taken as a break rather than as aliases: this is v0.x with an install base days old, and a permanent
  second spelling of every verb is worse to carry than one rename. Every option, exit code and behaviour is
  unchanged; only the path to each command moved.

  The old paths are kept as **hidden aliases that run nothing** — each prints where its verb went and exits
  2, the command line's own "that was wrong":

  ```
  $ botmaker validate
  error: `botmaker validate` moved: use `botmaker plugin validate`. The four plugin verbs are under
  `botmaker plugin`; a bot's are under `botmaker bot`.
  ```

  That is the whole value over deleting them, and it is why they are aliases of one command rather than four
  files: picocli's own answer is `Unmatched argument: 'validate'`, which teaches nobody where the verb went.
  They come out at 1.0.0.

### Added

- **`botmaker doctor`** — Java, Maven, `gh`, `gh auth`, `$BOTMAKER_STUDIO` and the projects root, answered
  together. No new capability: every verb already reports the tool it is missing, *at the moment it is
  needed*, which is halfway through the first real use — `plugin publish` finds there is no `gh` after
  building, validating and resolving a coordinate. It reaches no network, changes nothing, and exits 1 only
  for a missing **required** tool; `gh` and Studio are warnings, since `--dry-run` and `--umbrella` are real
  answers. The Maven it names is the one the other verbs will run (`./mvnw` beats `$MAVEN_HOME` beats
  `PATH`), read through `Mvn.executable` rather than probed a second time.

## [0.0.12] — 2026-09-05

### Fixed

- **`publish` wrote a property name into the registry entry where a version belongs.** Found by publishing
  the SDK for real, which is what that exercise was for:

  ```json
  "minContractVersion" : "${botmaker.studioapi.version}"
  ```

  `Poms` reads a pom as XML on purpose — the scope checks ask what the pom *says*, and a toolkit dependency
  inheriting `provided` from a parent is still a broken plugin — so a version declared through a property
  came out as its own name. That is the **ordinary** shape of a plugin's pom in this project: every module
  pins its BotMaker upstreams through a property so `jitpack.yml` can inject the released tag at build time.
  A compatibility floor reading `${botmaker.studioapi.version}` is one nothing can be compared against.

  `Poms.properties` and `Poms.interpolate` are new and are used by `publish` alone; `Poms.dependencies`
  still answers what the pom says. And interpolation is not enough by itself here — this project's committed
  poms resolve that property to the cosmetic `0.0.0-SNAPSHOT` JitPack overrides — so **`publish` now refuses
  a contract version that is unresolved, blank or a snapshot**, naming `--min-contract-version` and, for a
  module of this project, the `STUDIO_API_TAG` in its own `.deps.env`. Same argument as the `-SNAPSHOT`
  refusal on `verifiedVersion`: the author knows the answer, the tool does not, and a wrong value in an
  entry is a wrong value a stranger reads.

## [0.0.11] — 2026-09-05

### Changed

- **The registry gate tells "nobody said" apart from "this host bundles nothing".** `BOTMAKER_BUNDLED_PLUGINS`
  **unset** still warns — the ids a host's own plugins own are then unreserved without anyone having decided
  that, which is the hole `Bundled` exists to close. `BOTMAKER_BUNDLED_PLUGINS` **set to the empty string**
  is now silent: it is a registry stating that its host bundles nothing, which has been literally true since
  `botmaker-studio` stopped shipping a plugin on 2026-09-02. Both resolve to `Bundled.none()`, so no verdict
  changes; what changes is that the registry can say it without printing a false warning on every pull
  request forever. A warning nobody can act on is how a real one stops being read.

### Fixed

- **Two comments that described the world before SDK v1.1.5.** `Bundled`'s javadoc and this module's
  `CLAUDE.md` both said the SDK declares `botmaker-plugin-toolkit` `optional` and that Studio answers that
  with a `runtime` dependency of its own. Neither is true: the SDK's toolkit is an ordinary `compile`
  dependency since v1.1.5, and Studio has had no toolkit at all since 2026-09-02. The reason for resolving
  every bundled coordinate onto **one** classpath is unchanged and still stated — any bundled plugin's
  `optional` dependency has the same shape — the SDK is now named as the historical example rather than the
  live one. No behaviour changed.

## [0.0.10] — 2026-09-05

### Fixed

- **`0.0.9`'s pins were right and it lost a race instead.** `maven-shade-plugin` 3.5.1 and
  `flatten-maven-plugin` 1.4.1 both ran on JitPack. The build then failed one step earlier than the
  packaging it was cut to repair:

  ```
  Could not find artifact com.github.LiQiyeDev:botmaker-plugin-host:jar:v0.0.5 in jitpack.io
  ```

  This module's tag is pushed seconds after `botmaker-plugin-host`'s, and JitPack builds a pinned
  dependency tag **on demand but does not queue** — so the cli build started while the plugin-host build
  was still running and could not resolve it. A build result is cached per tag, so it stays failed forever
  and only a new tag repairs it. `botmaker-plugin-host:v0.0.5` itself is fine and resolves clean.

  The umbrella's `release.sh` now **waits between links of the chain by default** again
  (`--no-wait-jitpack` opts out). Nothing in this module changed.

## [0.0.9] — 2026-09-05

### Fixed

- **`0.0.8` failed on JitPack too, and this module carried two of the offending pins.** JitPack's builder
  runs **Apache Maven 3.6.1**, and Maven refuses to execute a plugin whose `<prerequisites><maven>` exceeds
  its own version — before publishing anything. `flatten-maven-plugin` 1.6.0 and `maven-shade-plugin` 3.5.3
  both ask for 3.6.3. Pinned to **1.4.1** and **3.5.1**.

  Shade matters more here than anywhere else: it is bound unconditionally rather than behind a profile, so
  its failure takes down the **main** artifact — the library `com.botmaker.cli.validate` that the plugin
  registry's CI resolves to decide a pull request — and not merely the `all` classifier.

  Use `0.0.9`; `0.0.8` was never published.

## [0.0.8] — 2026-09-04

### Fixed

- **The pin `0.0.7` added was itself unbuildable on JitPack**, so the library is still not resolvable at
  that version. `maven-compiler-plugin` raised its own Maven prerequisite to 3.6.3 in 3.12.0 and JitPack's
  Maven is older, so 3.13.0 failed with `requires Maven version 3.6.3`. Pinned to **3.11.0**, which is what
  `botmaker-shared` has always used. The rpm, the deb and the release jar are unaffected as before.

## [0.0.7] — 2026-09-04

### Fixed

- **The Maven artifact is resolvable from JitPack again.** The `.rpm`, the `.deb` and the jar attached to a
  GitHub Release were never affected — they are built by this repository's own CI. What was broken is the
  **library**: `com.botmaker.cli.validate` is resolved as a dependency by the plugin registry's CI, and no
  release of it since 2026-09-02 could be resolved at all, because `botmaker-studio-api` and this pom did
  not pin `maven-compiler-plugin` and JitPack's Maven defaults it to 3.1, which predates
  `maven.compiler.release` and builds with `source 5`. So the gate that decides a pull request could not
  load the checks its author had already run — which is the one property the two-artifact split exists to
  guarantee. Pinned to 3.13.0 here and in every module upstream of it.

## [0.0.6] — 2026-09-04

### Added

- **Tab completion, and `botmaker completion` that prints it.** `botmaker <TAB>` offers the verbs,
  `botmaker bot new --<TAB>` the options, and an option's enum values complete too. The rpm and the deb
  install the script at `/usr/share/bash-completion/completions/botmaker`; for the jar,
  `source <(botmaker completion)`. One script serves bash and zsh, since zsh reads it through
  `bashcompinit`.
  **It is generated by the command it completes, never committed.** A checked-in completion file is a third
  statement of what the options are — beside the parser and the usage text — and it is the one that fails
  silently: it does not break, it just stops offering a verb somebody added. That is the argument this
  program already made for taking picocli at all, applied to the shell, and a test now asserts the script
  names every registered subcommand. No new dependency: `picocli.AutoComplete` is in the jar already.

### Fixed

- **`bot new --from` renames the project, not only its package.** The pom came out half-renamed: `groupId`
  changed and `artifactId` did not, so `bot new farm --from …` produced a project called `farm` that built
  `base-0.0.1-SNAPSHOT.jar` and collided in `~/.m2` with every other copy of the same template. The
  groupId had only changed by accident, because it happened to equal the declared package prefix and the
  text pass caught it. The rule is now stated rather than incidental: **class names, file names and javadoc
  keep the author's wording — the Maven coordinate is the project's identity and takes the new name.** A
  dependency that happens to share the old artifactId is left alone, and so is a `<parent>`.
- **`--version` prints the version.** It answered `botmaker (dev)` on an rpm calling itself
  `botmaker-0.0.5-1`, because the manifest carried the pom's cosmetic `0.0.0-SNAPSHOT` — the same JitPack
  property that cost `v0.0.1` its release asset, surfacing in a third place. The release job passes the tag
  as `-Dbotmaker.cli.version`, shade writes it to `Implementation-Version`, and a build nobody released
  still says `(dev)`, which is true of it.

## [0.0.5] — 2026-09-04

### Fixed

All three found by publishing the first template for real — `LiQiyeDev/botmaker-base`, gallery pull request
&#35;1 — which is what that exercise was for. None of them could have been caught by a test that stubs `gh`.

- **A blank pom targets the platform, not the JVM that wrote it.** `maven.compiler.release` was
  `Runtime.version().feature()`, copied from Studio's `MavenService` where it is right: Studio creates a
  project on the machine that will build it. A project created here *travels* — it is one `bot publish`
  away from being a template somebody else downloads — so the running JVM is the one thing that must not
  reach the file. The first template was composed on a Java 27 box and would have answered
  `release version 27 not supported` to every author on 25, for a project containing one `println`. It is
  25 now: the platform's own baseline, which a newer JDK compiles happily.
- **`publish` and `bot publish` fork only when a fork is needed.** Both opened their pull request by
  forking, and GitHub does not fork a repository into the account that already owns it — so the gallery's
  and the registry's own maintainer was refused by the step that submits. The branch now goes straight onto
  the target when the authenticated user can push there (`repos/<slug>` → `.permissions.push`), and through
  a fork otherwise. Same pull request either way; only the head branch moves.
- **`gh repo fork --remote=false` is not a flag.** With a repository argument `gh` refuses it outright —
  `the --remote flag is unsupported when a repository argument is provided` — so *every* pull request either
  command has ever tried to open failed at that line. Both call sites drop it.
- **`bot publish` initialises `main`, not `master`.** `git init` on a machine with no `init.defaultBranch`
  gives `master`, and the branch name is in every URL the published entry's readers follow.

## [0.0.4] — 2026-09-04

### Fixed

- **The rpm is signed, so `sudo dnf install botmaker` completes.** `v0.0.3` published a correctly-signed
  *index* over an unsigned *package*, and dnf refused the transaction at its last step —
  `La vérification OpenPGP du paquet "botmaker-0.0.3-1.noarch" … a échoué : Le paquet n'est pas signé`,
  after downloading 2.6 MB. The reasoning behind not signing was that `repomd.xml.asc` covers
  `primary.xml`, which carries the package's checksum, so the index signature is already a signature over
  the payload. That chain is real and **apt accepts it**; dnf does not, because `gpgcheck` and
  `repo_gpgcheck` are two independent switches and the published `botmaker.repo` sets both — the first is
  the package's own header signature and nothing was producing one. nfpm now signs the rpm header with the
  same key the repository indexes are signed with (`NFPM_RPM_KEY_FILE` written from the existing
  `GPG_PRIVATE_KEY` secret), and a signing failure is a red job rather than a package that installs
  everywhere except under this project's own repository. The deb stays unsigned deliberately: debsigs
  signatures are not what apt checks.

## [0.0.3] — 2026-09-04

### Added

- **`sudo dnf install botmaker` and `sudo apt-get install botmaker`.** The release was a bare jar you ran
  with `java -jar` from whatever directory it landed in. It is now also an `.rpm` and a `.deb` — one noarch
  jar at `/usr/share/botmaker/`, a launcher at `/usr/bin/botmaker`, requiring a Java 25 runtime and
  *recommending* Maven — built by nfpm from one description and republished as signed dnf/apt repositories
  on GitHub Pages. Both packages are attached to the release as well, because the repository carries the
  latest version only. The JBang alias and the `java -jar` download are unchanged.
- **`botmaker bot` — a second noun, and the half of the platform that had no command.** The four verbs are
  all about a plugin; a *bot*, and in particular a bot published as a starting **template**, had nothing.
  Since a blank project names no plugin (2026-09-04), the richer starting point has to be a published bot
  carrying the `template` tag — and making one meant a repository, a push, a release and a hand-written
  gallery entry, by hand, with no error until an install 404'd on somebody else's machine.
  - **`botmaker bot new <name>`** writes a blank project — a pom, one `main()`, and
    `botmaker-template.properties`. No SDK and no plugin of any kind, which is Studio's own blank shape.
    `--from <owner/repo>` starts from a published template instead: its release archive is downloaded and
    **only its package** is renamed, exactly as Studio's `TemplateProject` does it.
  - **`botmaker bot publish`** creates the repository and pushes, cuts the release, downloads that release
    archive to prove an install can fetch it, then forks the gallery, writes `bots/<owner>-<repo>.json` and
    opens the pull request. `--template` adds the reserved tag. `--dry-run` prints the entry and nothing
    else.
- **`publish --tag <tag>`** — the published version the registry's gate will resolve. Spelled `--tag`
  because `--version` is taken by the standard help mixin, and because what JitPack serves under is a tag.

### Fixed

- **`publish` no longer composes an entry the registry cannot resolve.** The entry's `verifiedVersion` was
  the working pom's `<version>`, which is wrong twice over: a freshly generated plugin is
  `0.1.0-SNAPSHOT` — `botmaker new`'s own default — and JitPack resolves no snapshot, so `botmaker new`
  followed by `botmaker publish` produced a pull request whose gate failed in the *registry's* CI, which is
  the one experience the two-caller design exists to prevent. Deeper: JitPack serves an artifact under the
  **git tag**, and a pom `<version>` matches it only by coincidence. The entry now names the newest tag on
  the working copy, `--tag <tag>` overrides it, and a `-SNAPSHOT` is refused by name with the sentence that
  says what to do.
- **`publish` follows its own pointers before opening a pull request.** The coordinate is resolved through
  `Subjects.fromCoordinate` — literally the gate's first step — and `--repo` is confirmed with
  `gh repo view`. A coordinate nobody can download and a repository nobody can visit are both refusals now,
  and both cost seconds where finding out in CI costs a round trip.

## [0.0.2] — 2026-09-02

### Changed

- **Compiled for Java 25 (LTS).** The executable `botmaker-cli-all.jar` needs a Java 25 runtime, and so does
  the plugin registry's CI, which resolves the main artifact and calls the validator.

### Fixed

- **The executable jar is attached to the release again.** `v0.0.1` published no asset: `jreleaser.yml`
  looked for `target/botmaker-cli-{{projectVersion}}-all.jar`, and shade names the jar after the *pom's*
  version — the cosmetic `0.0.0-SNAPSHOT` that JitPack overrides with the tag — so the path it resolved to,
  `target/botmaker-cli-0.0.1-all.jar`, never existed. The README's
  `releases/latest/download/botmaker-cli-all.jar` install line was a 404 for the whole of `v0.0.1`. The
  workflow now renames the shaded jar to that stable name before JReleaser runs, and fails loudly if shade
  attached nothing, so exactly one name exists from the build onward.

## [0.0.1] — 2026-09-02

First release. `0.x` because the contract and the loader it is built on are both `0.x`, and a release of
either forces a release of this one: flatten bakes both pins into the pom the plugin registry's CI resolves,
and a gate loading plugins with a different loader than Studio's is a gate that admits plugins Studio then
refuses.

**Install:** the executable jar is attached to this release as `botmaker-cli-all.jar`, at a stable name, so
the README's install line can be `releases/latest/download/…`. `com.botmaker.cli.validate` is the **main**
artifact, resolved as a library — see below for why the two are separate.

### Added

- **The module** — the eleventh BotMaker repository, and the first aimed squarely at somebody who does not
  work on BotMaker at all. Four verbs around the plugin platform: `new`, `validate`, `run`, `publish`.
- **`com.botmaker.cli.validate` is a library, and that is the point of the module's shape.** The main
  artifact is the library and the executable jar is the `all` classifier, because the validator has two
  callers in two repositories — the plugin author running `botmaker validate` and the plugin registry's CI
  deciding a pull request — and a submission that fails for a reason its author could not have seen coming
  is exactly what the gate exists to prevent. The package prints nothing, spawns nothing and reaches no
  network: it is handed a `PluginSubject` of resolved facts.
- **The seven checks** — `classpath`, `loads`, `id`, `palette`, `value-types`, `editors`, `pom-scopes`. All
  seven are always reported: a check whose predecessor made it unanswerable is a `SKIP` with the reason,
  never silence, because a report that shrinks when things go wrong hides how much it did not look at.
- **`botmaker new`** — shells to `botmaker-plugin-archetype` and carries no templates of its own. The
  generated shape has exactly one source of truth; three of the things it gets right (the dependency scopes)
  are wrong in ways that produce no compile error.
- **`botmaker validate [dir]`**, and **`--coordinate G:A:V`** for a published artifact. The second is the one
  that catches a plugin which builds on the author's machine and publishes a pom nobody else can resolve —
  the shape of the `0.0.0-SNAPSHOT` bug that shipped in every SDK up to v1.0.24.
- **`botmaker run`** — `mvn install` into `~/.m2`, one idempotent dependency added to a bot project's pom,
  and Studio launched on it. **No tag is pushed**: Maven checks `~/.m2` before JitPack, which is the same
  property the SDK has had all along. It does *not* create a bot project, because composing one means
  composing its pom and only the thing that knows the whole plugin set can write the file that names them.
- **`botmaker publish`** — validates, composes the registry entry from what the plugin already says about
  itself, and opens the pull request with `gh`. `--dry-run` prints the entry and opens nothing. The author
  never hand-edits `index.json`.
- **The registry entry is one file, `plugins/<plugin-id>.json`, and the index is generated from those
  files.** Two authors publishing on the same day open two pull requests with no line in common, and a
  second plugin cannot take an id git already holds a file for — the "already claimed" arm of the `id`
  check becomes a property of the layout rather than of a scan somebody has to remember. Value type ids are
  not filenames, so those still need the scan, and `Registry.claimedValueTypeIds` is what fills the
  `PluginSubject` parameter a local run always leaves empty. An entry carries `verifiedVersion` beside
  `verifiedAt`: a date with no artifact beside it says nothing about what was checked.
- **`com.botmaker.cli.registry.RegistryGate`** — the check that decides a registry pull request, run from
  the registry's CI against this module's **main** artifact. It is here rather than there for the same
  reason the validator is a library at all: it has to be the code the author already ran. It parses two
  positional arguments by hand rather than with picocli, and reads attacker-chosen paths from a file rather
  than from a shell command line.
- **The gate also reserves the ids the host's own plugins own** (`Bundled`, `BOTMAKER_BUNDLED_PLUGINS`).
  A plugin the host *ships* has no entry file, so `com.botmaker.sdk` and the SDK's seventeen value type ids
  were claimed by nobody: a submission taking one passed every check and then lost silently inside
  `ValueCatalog.merge`. The gate resolves the named coordinates and asks the plugins for their ids rather
  than carrying a list that would drift. `Subjects.fromCoordinates` resolves several coordinates onto **one**
  classpath, which is what a host has — the SDK's toolkit dependency is `optional` and so not transitive, and
  `SdkPlugin` cannot be constructed without it.
- **`botmaker publish --dry-run` prints the entry on stdout and nothing else**, so it can be redirected into
  the entry file when `gh` is not installed. The report moved to stderr, which is the rule `Console` already
  stated and this command was breaking.
- **The command line is picocli, and the dependency is `optional`.** `--help` is generated from the same
  annotated fields that parse, so it cannot fall behind them, and an option nobody declared is refused with
  a suggestion instead of ignored. `optional` means it is not transitive: the executable jar carries it and
  the plugin registry, which resolves the main artifact as a *library*, does not — so the rule that
  `com.botmaker.cli.validate` knows no command line is now true of the dependency graph as well as of the
  source.

### Deliberately absent

- **JavaFX.** `javafx-controls` is `provided`, only so `SlotEditor` can be named. That makes the `editors`
  check narrower than it reads — an editor's *predicate* is checked and its *node* is not — and the check
  says so rather than implying otherwise. Carrying JavaFX would make this a per-OS download, and the
  single-jar promise is worth more; the node is seen the first time anybody clicks the slot, which is what
  `botmaker run` is for.
- **`botmaker-plugin-toolkit`.** `StubContexts` is written here rather than using the toolkit's
  `TestContexts`, for the same reason `botmaker-studio` may not depend on the toolkit: it is a *plugin's*
  dependency, resolved onto the plugin's own classloader so that two plugins may hold two versions of it.
- **An embedded Maven resolver.** Maven is shelled to, so that `validate` resolves what the author's own
  build resolves — and so that the registry's CI and the author get the same answer.
- **Any claim about safety.** A plugin runs arbitrary code in Studio's process. Every check here asks
  whether a plugin *works*; none asks whether it is *safe*, and the registry is a curated index with a
  working gate, never a security boundary.
