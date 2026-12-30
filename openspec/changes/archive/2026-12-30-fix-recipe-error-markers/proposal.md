## Why

OpenRewrite does not throw when a recipe fails on a file. It attaches the error to the file and
carries on, and printing the file prints the error as well. Atunko therefore wrote text such as
`~~(Unable to download ...)~~>` into the user's files and reported the run as successful. This was
seen in `gradle-wrapper.properties` when the wrapper download was blocked. Warnings that a recipe
attaches ended up in files the same way.

OpenRewrite's Maven plugin stops before writing anything when a file carries an error, and prints
only search results into files.

## What Changes

- A recipe that fails on any file counts as a failed recipe: it is reported with the file and the
  reason and contributes no changes. Other recipes in the run are not affected (CORE_0024.6).
- That includes errors while a recipe scans the project, which leave no trace in its results.
- Errors and warnings are never part of a change. Search results still are, because they are the
  output of a search recipe.

- Warnings are part of the result instead. The CLI prints them on stderr, with or without a
  daemon, and the TUI and Web UI show them with the results.

## Capabilities

### Modified Capabilities

- `recipe-execution`: errors of a recipe are reported and stay out of files

## Impact

`atunko-core` (`RecipeExecutionEngine`, `FileContent`, `ExecutionResult`) and the result output of the
CLI, daemon, TUI and Web UI. The daemon protocol is unchanged: it already carries warnings.
