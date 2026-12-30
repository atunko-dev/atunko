## Why

Writing the documentation found: `tui --help` and `webui --help` exit 2; the TUI and the Web UI do
not list each other's saved runs; workspace runs silently skip unreadable projects; the options
screen hints at keys that do nothing.

## What Changes

Those four are fixed. Skipped projects are a new requirement (CORE_0010.5).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `cli-recipe-execution`: CORE_0010.5.

## Impact

Core, CLI, TUI, Web UI.
