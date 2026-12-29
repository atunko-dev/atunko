# Tasks

## 1. reqstool

- [x] 1.1 Add CORE_0024, CORE_0024.1 to CORE_0024.6, CORE_0023.8, TUI_0001.31 and
      WEB_0001.18 to `docs/reqstool/requirements.yml`
- [x] 1.2 Add the matching SVCs, listed in this change's specs, to
      `docs/reqstool/software_verification_cases.yml`

## 2. Core: project-relative paths

- [x] 2.1 Tests first, `@SVCs({"atunko:SVC_CORE_0024.1"})`: single-module Gradle layout, Maven
      layout, source directory outside the project, and a project opened through a symlink,
      each parsed, changed and applied to a temporary copy
- [x] 2.2 `ProjectSourceParser.parseWithCapabilities(projectDir, info)` with
      `@Requirements({"atunko:CORE_0024.1"})`; remove `findRelativeTo`; pass the directory from
      `ParsedSourcesCache`; update existing callers and test doubles

## 3. Core: chained run

- [x] 3.1 Tests first, `@SVCs({"atunko:SVC_CORE_0024", "atunko:SVC_CORE_0024.2"})`: two
      recipes changing one file, a recipe depending on an earlier one's output, a change undone
      by a later recipe, and the input list left unmodified
- [x] 3.2 Tests first, `@SVCs({"atunko:SVC_CORE_0024.3"})`: rename, rename then edit, create
      then edit, create then delete, and two files swapping names, all through `ChangeApplier`
- [x] 3.3 Extend `FileChange` (`previousPath`, `recipeNames`) and `ExecutionResult` (failures)
- [x] 3.4 Implement `RecipeExecutionEngine.execute(List<RecipeEntry>, sources)` with
      `@Requirements({"atunko:CORE_0024", "atunko:CORE_0024.2"})`
- [x] 3.5 Move handling in `ChangeApplier` with `@Requirements({"atunko:CORE_0024.3"})`

## 4. Core: options and failures

- [x] 4.1 Tests first, `@SVCs({"atunko:SVC_CORE_0024.4", "atunko:SVC_CORE_0024.5"})`: text,
      Boolean and list options applied; unknown, missing and badly typed options rejected;
      option on a recipe from a user jar; option on a declarative recipe
- [x] 4.2 Bind and validate options with
      `@Requirements({"atunko:CORE_0024.4", "atunko:CORE_0024.5"})`
- [x] 4.3 Tests first, `@SVCs({"atunko:SVC_CORE_0024.6"})`: a failing recipe between two good
      ones, a composite with an invalid sub-recipe, and a recipe whose own validation throws
- [x] 4.4 Report failures per recipe with `@Requirements({"atunko:CORE_0024.6"})`
- [x] 4.5 `WorkspaceExecutionEngine` uses the core run and accepts `RecipeEntry` lists

## 5. Daemon and CLI

- [x] 5.1 Tests first, `@SVCs({"atunko:SVC_CORE_0023.8"})`: options and two recipes on one file
      through a running daemon, a move over the wire, and an invalid recipe not retried
- [x] 5.2 `DaemonMessage.Execute` and `ChangedFile`, `DaemonServer.execute` with
      `@Requirements({"atunko:CORE_0023.8"})`, `RunCommand` mapping and output for moved files

## 6. TUI

- [x] 6.1 Tests first, `@SVCs({"atunko:SVC_TUI_0001.31"})`: save, load and run a configuration
      with options; loading another configuration clears the old options
- [x] 6.2 `loadRunConfig` restores options with `@Requirements({"atunko:TUI_0001.31"})`;
      `runSelectedRecipes` calls the core run for one project and for a workspace; failures go
      to the existing error screen
- [x] 6.3 End-to-end controller test with the real engine: two recipes and one option on a Gradle
      layout, checked on disk

## 7. Web UI

- [x] 7.1 Tests first, `@SVCs({"atunko:SVC_WEB_0001.35"})`: loaded options are used for the run
      and written back on save
- [x] 7.2 `RecipeBrowserView` and `ExportConfigDialog` keep options, with
      `@Requirements({"atunko:WEB_0001.18"})`; both run paths call the core run

## 8. Wrap-up

- [x] 8.1 Update the Antora pages for execution, options and run configurations
- [x] 8.2 `./gradlew spotlessApply`, then `./gradlew build`; `openspec validate --all --strict`
- [x] 8.3 Re-run the three reproductions from the proposal on a packaged build
