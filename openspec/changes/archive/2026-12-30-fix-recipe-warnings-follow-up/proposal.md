## Why

Review of #222 found that warnings are lost when a run fails, that a later recipe's warning with the
same text is dropped, and that the TUI cannot scroll to warnings below the panel.

## What Changes

CORE_0024.9 covers failed runs; the TUI scrolls warnings with PgUp/PgDn.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `recipe-execution`: CORE_0024.9.

## Impact

Engine, daemon protocol (`recipeFailed` carries warnings), CLI and TUI.
