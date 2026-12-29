## Context

`RecipeExecutionEngine.execute(name, sources)` activates one recipe by name and runs it on a
list of parsed sources. Five callers use it: `TuiController`, `RecipeBrowserView` (single
project and workspace), `WorkspaceExecutionEngine`, `DaemonServer` and `RunCommand`. All but
the last loop over several recipes, always starting from the same original sources, and
concatenate the results. None passes options.

`ProjectSourceParser` receives a `ProjectInfo`, which does not know its project directory, so
it derives a base path from the directories it parses. The base only equals the project
directory when a pom or a second module widens the common ancestor.

The parsed sources come from `ParsedSourcesCache` and are shared between runs, so a run must
not modify them.

## Goals / Non-Goals

**Goals**

- What a dry run shows is what gets written, in the right place.
- Running several recipes gives the same result as running and applying them one by one.
- One implementation of the run in `atunko-core`, used by every front end.

**Non-Goals**

- Changing which files are parsed, or adding source-set markers. That is the follow-up
  change (CORE_0025).
- Reporting exceptions OpenRewrite swallows inside a recipe's visitor.
- Applying `RecipeEntry.exclude`.
- Updating the parsed-source cache with a run's output. Files changed on disk are re-parsed,
  as today.

## Decisions

1. **The project directory is the base path.** `parseWithCapabilities(Path projectDir,
   ProjectInfo info)` replaces the one-argument form, and `ParsedSourcesCache`, which already
   receives the directory, passes it on. Both sides are resolved to real paths first, because
   the Gradle Tooling API can return canonical paths when the project was opened through a
   symlink. A source directory outside the project gets a `../` path, which `ChangeApplier`
   resolves back to the right file.
   *Alternative*: a `projectDir` field in `ProjectInfo`. Rejected: `ProjectEntry` and the cache
   already pair the two, so it would be stored twice.

2. **The engine takes the ordered recipes and owns the loop.** New
   `execute(List<RecipeEntry> recipes, List<SourceFile> sources)`. For each recipe it runs
   against the current list, then builds the next list by replacing, removing and adding
   files according to the results. The input list is never modified.
   *Alternative*: wrap all recipes in one OpenRewrite composite. Rejected: a composite repeats
   its recipes in further cycles, which differs from running them one by one, and one invalid
   recipe would invalidate the whole run.

3. **Changes are computed at the end, by source file id.** OpenRewrite keeps a source file's
   id through edits and renames; a trial with `ChangeType`, `RemoveUnusedImports`,
   `SimplifyBooleanExpression`, `ChangePackage` and `RenameFile` in sequence kept the id
   throughout. Comparing the original list with the final one gives edits, moves, new files
   and deletions. Files whose path and text end up unchanged are left out.

4. **`FileChange` gains `previousPath` and `recipeNames`.** `previousPath` is set only for a
   move. `recipeNames` lists the recipes that touched the file, in run order; the daemon
   currently reports one recipe per change, which no longer fits a net change. The existing
   three-argument constructor stays. `ChangeApplier` handles all removals before any writes,
   so that two files swapping names do not delete each other.

5. **Options are bound by OpenRewrite's own loader.** Activate the recipe by name, then, when
   options are present, create it again with `RecipeLoader.load(recipe.getClass(), options)`
   using that class's own class loader, which keeps user-supplied jars working. The trial
   showed that text such as `"true"` is converted for a Boolean option, that a badly typed
   value throws, and that an unknown option name is silently accepted. The recipe activator
   therefore checks the names against the recipe's declared options itself. Declarative YAML
   recipes declare no options, so any option on them is reported as unknown. In the TUI, the
   text entered for a list option is split at commas outside parentheses, because method
   patterns contain commas.

6. **The engine reports failures; callers decide.** `ExecutionResult` gains a list of
   failures (recipe name and message). A failed recipe contributes nothing and the next one
   continues from the last good state. Existing behaviour is kept: the Web UI's
   single-project run shows the failures and keeps the other recipes' changes, while the TUI,
   workspace runs, daemon and CLI treat any failure as a failed run and write nothing. The
   single-recipe `execute(name, sources)` delegates to the new method and throws on failure.

7. **Validation failures become visible, when the configuration causes them.** Today a recipe
   with a missing required option runs and reports no changes. It now fails with, for example,
   `missing required option newFullyQualifiedTypeName`. OpenRewrite's own validation cannot be
   used as is. Several bundled recipes throw from it when an option is unset, eight accept an
   unset option they declare as required, and seven that declare nothing as required still fail
   it. So a failed or throwing validation only rejects the recipe when a required option has no
   value, when the user set options, or when a sub-recipe in a recipe file is misconfigured. All
   667 bundled declarative recipes pass validation, so the last case only concerns
   user-written files.

8. **Daemon request carries `List<RecipeEntry>`** in place of the separate name list and the
   text-only options map, so list and Boolean values survive. `ChangedFile` gains
   `previousPath` and `recipeNames`. A misconfigured recipe gets its own reply type, so the client
   does not mistake it for a daemon problem and repeat the run in-process.

9. **Web UI keeps loaded options.** `RecipeBrowserView` holds the options of the loaded run
   configuration by recipe name and uses them when running, saving and exporting. Loading
   another configuration replaces them.

## Risks / Trade-offs

- [Results change for runs with several recipes] → Intended, and the main reason for the
  change. Tests compare against applying the recipes one at a time.
- [Later recipes act on trees whose type information is stale after an earlier recipe] →
  OpenRewrite composites have the same property.
- [Fewer entries in the results view, since a file is listed once] → `recipeNames` tells which
  recipes were involved.
- [Memory: original and current trees are both held during a run] → Unchanged files are
  shared, so only modified files are held twice.
- [A run configuration listing one recipe twice with different options] → The core engine runs
  both. The TUI and Web UI identify recipes by name, so they keep only the last one's options.
- [Saved run configurations with invalid options now fail] → The message names the recipe and
  the option.

## Migration Plan

One pull request. No data migration. Rollback is a revert.

## Open Questions

- none
