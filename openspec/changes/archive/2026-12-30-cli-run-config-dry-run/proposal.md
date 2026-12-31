## Why

`atunko run` can only run one recipe without options, and always writes. Saved run configurations,
which the TUI and Web UI create, can be exported to build plugin files but not run.

## What Changes

- `run --config <file>` runs a saved run configuration (CLI_0010).
- `run --dry-run` prints unified diffs and writes nothing (CLI_0011).
- `run --option name=value` sets recipe options (CLI_0012).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `cli-recipe-execution`: CLI_0010, CLI_0011, CLI_0012.

## Impact

`RunCommand`; unified diff and list-value splitting move to `atunko-core` so that the CLI, TUI and
Web UI share them. No daemon protocol change: it already carries recipe lists with options.
