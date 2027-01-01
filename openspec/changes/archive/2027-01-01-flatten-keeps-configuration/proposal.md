## Why

Flattening replaced a composite by the names of its sub-recipes. The options and preconditions the composite gave them
were lost, so configured composites failed, or changed more files than the composite would.

## What Changes

- Core flattens a composite into steps: a recipe entry plus the position of the part inside the composite.
- TUI and web UI run those steps. Flattening now works with exclusions too.

## Capabilities

### Modified Capabilities

- `recipe-execution`: flattened composites keep their configuration.
