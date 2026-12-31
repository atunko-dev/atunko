## Why

The web UI looks unfinished: every button is styled as the primary action, so nothing stands out, and
it does not carry the atunko brand or a dark mode.

## What Changes

- Aura theme instead of Lumo, with the brand teal as accent and light/dark following the browser (WEB_0005.1).
- Dry Run is the one primary button of the main view; other actions are secondary or tertiary (WEB_0005.2).
- Layout: logo and project path in the header, tag filter next to the search field, selection actions
  above the list, configuration and run actions in a bottom bar with a selection count.

## Capabilities

### New Capabilities

- `web-visual-design`: theme and action hierarchy of the web UI

## Impact

`atunko-web`, the web UI docs page and the button convention in `CLAUDE.md`.
