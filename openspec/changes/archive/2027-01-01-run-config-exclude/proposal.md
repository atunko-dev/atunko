## Why

A run configuration could list `exclude` under a recipe, but no run honoured it: the CLI refused the file, and the
TUI and web UI dropped the field and ran the whole composite.

## What Changes

- The engine leaves out the excluded sub-recipes, at any depth, and keeps the composite's preconditions (CORE_0008.2).
- A run fails, rather than applying too much, when an excluded name is not a sub-recipe of the recipe or sits inside a
  composite that is written in Java.
- The TUI and web UI keep the exclusions of a loaded configuration when they run, save and export it.
- `run.schema.json` describes the `workspace` block.

## Capabilities

### Modified Capabilities

- `load-run-config`: excluded sub-recipes are not run

## Impact

`atunko-core`, `atunko-cli`, `atunko-tui`, `atunko-web`, docs. Export still refuses exclusions.
