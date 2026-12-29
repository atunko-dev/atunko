## Why

Running recipes from Atunko can produce wrong results on disk. Three defects were
reproduced on `main` (5b8f624) with small sample projects:

- **Wrong folder.** On a single-module Gradle project, running `RemoveUnusedImports` from
  the TUI wrote `main/java/com/ex/B.java` and left `src/main/java/com/ex/B.java` untouched.
  Source paths are relative to the common ancestor of the parsed directories (`src/`), but
  changes are applied relative to the project directory.
- **Lost changes.** With `RemoveUnusedImports` and `SimplifyBooleanExpression` selected, only
  the second recipe's change survived. Every recipe runs on the original sources, and each
  result overwrites the file written for the previous one.
- **Ignored options.** Options set in the TUI are saved to the run configuration but never
  reach the engine, so `ChangeType` with valid options reports no changes. Loading a run
  configuration also drops its options.

A run also handles renames badly: the file is written under its new name and the old file
stays, leaving duplicate classes.

## What Changes

- Source paths are always relative to the project directory.
- The core engine runs an ordered list of recipes with their options. Each recipe sees the
  output of the one before it, and the run returns one net change per file.
- Renamed files are moved: the old path is removed when the change is applied.
- Options are passed to the recipe and validated. An unknown, missing or badly typed option
  fails that recipe with a message naming it, instead of reporting "no changes".
- Loading a run configuration restores options in the TUI. The Web UI, which has no option
  editor, keeps loaded options and uses them for runs, saves and exports.
- The daemon runs the same core operation and honours the options in the request.
- The recipe loops in the TUI, Web UI, workspace engine and daemon are removed in favour of
  the core operation.

Out of scope, each handled separately or later: which files are parsed (test sources,
submodules, Gradle build files, the CLI's Java-only parser), the contents of exported build
snippets, new CLI flags for options, a Web option editor, and the `exclude` list of a run
configuration, which is also stored but not applied today.

## Capabilities

### New Capabilities

- none

### Modified Capabilities

- `recipe-execution`: project-relative paths, chained recipes, net changes, renames, options
  and per-recipe failures (CORE_0024 and sub-requirements).
- `lst-cli-daemon`: daemon executions use the core multi-recipe run, including options
  (CORE_0023.8).
- `tui-recipe-options`: options are restored when a run configuration is loaded
  (TUI_0001.31).
- `web-recipe-execution`: options from a loaded run configuration are kept and applied
  (WEB_0001.18).

## Impact

- `atunko-core`: `RecipeExecutionEngine`, `WorkspaceExecutionEngine`, `FileChange`,
  `ExecutionResult`, `ChangeApplier`, `EnvironmentProvider`, `ProjectSourceParser`,
  `ParsedSourcesCache`.
- `atunko-tui`: `TuiController`. `atunko-web`: `RecipeBrowserView`, `ExportConfigDialog`,
  result dialogs. `atunko-daemon`: `DaemonServer`, `DaemonMessage`. `atunko-cli`:
  `RunCommand`.
- Daemon wire format changes. Client and daemon already refuse to talk across Atunko
  versions, so no compatibility layer is needed.
- Run configuration files keep their format. A file whose options were silently ignored
  before will now have them applied, or be reported as invalid.
- No new dependencies.
- Docs: Antora pages covering execution, options and run configurations.
