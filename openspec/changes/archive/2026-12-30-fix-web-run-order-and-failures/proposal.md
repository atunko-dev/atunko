## Why

The web UI behaves differently from the CLI and the TUI in two ways. When one recipe of a run fails,
it still writes the changes of the others. And it sorts the recipes of a loaded run configuration by
name, so they run in another order than the configuration states.

## What Changes

- A failed recipe fails the run of that project: nothing is written and the failure is shown
  (WEB_0001.20).
- The recipes of a loaded run configuration keep their order in the run order dialog, and when saved
  or exported (WEB_0001.19).

## Capabilities

### Modified Capabilities

- `web-recipe-execution`: all-or-nothing runs, configuration order kept

## Impact

`atunko-web` only.
