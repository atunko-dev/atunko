## Why

A review of the documentation found five defects in the code.

## What Changes

- `atunko --version` prints a version.
- The TUI run dialog shows the option editor when `o` is pressed.
- The web UI no longer selects a composite the user did not check under (the defect fixed in the TUI).
- `run --git-checkpoint` messages go to stderr.
- The TUI and web UI name the projects a workspace scan skipped.

## Capabilities

### Modified Capabilities

- `cli-recipe-execution`: version option (CLI_0013).

## Impact

CLI, TUI, web UI and core (`Workspace`, `SessionHolder`).
