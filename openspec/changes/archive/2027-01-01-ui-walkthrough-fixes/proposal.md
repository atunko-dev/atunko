## Why

Clicking through the web UI and driving the TUI on real sample projects showed that a selected composite could fail or
run twice, that recipe files in the config directory did not work everywhere they are documented to, and that the web
UI, which has no login, was reachable from the network.

## What Changes

- The web UI runs, saves and lists a selected composite without also running its sub-recipes (WEB_0001.22); the TUI
  saves it the same way (TUI_0001.32).
- Config directory recipe files work in `run` through the daemon and in the web UI (CORE_0020.4).
- `webui` listens on localhost only; `--host` changes that (WEB_0006).
- Nothing is written over the TUI (TUI_0001.33).
- Run configuration names with `/` or `\` are refused (CORE_0007.2).

## Capabilities

### Modified Capabilities

- `save-run-config`, `recipe-discovery`, `web-ui-launch`, `web-recipe-execution`, `tui-launch`

## Impact

`atunko-core`, `atunko-cli`, `atunko-daemon`, `atunko-tui`, `atunko-web`, docs. Anyone who reached the web UI from
another machine now needs `--host 0.0.0.0`.
