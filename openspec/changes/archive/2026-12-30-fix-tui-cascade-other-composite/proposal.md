## Why

Selecting "Rename package name" also selected "Update Jackson package names from 2.x to 3.x", which
consists of that recipe only, and the run dialog then ran the composite instead of the rename.

## What Changes

A composite becomes selected by cascade-up only when the toggled row is listed under it. A recipe
with configured options is not dropped from a run as covered by a composite (TUI_0001.17).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `tui-cascade-selection`: TUI_0001.17.

## Impact

`TuiController`.
