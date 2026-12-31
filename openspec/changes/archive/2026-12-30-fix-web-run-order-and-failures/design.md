## Decisions

- Use `ExecutionResult.orThrow()`, as the TUI and the workspace engine do. A dry run shows no diff
  then, which also matches the TUI.
- Order the selection in the view (configuration order, then display name); the run order dialog keeps
  the order it is given.
