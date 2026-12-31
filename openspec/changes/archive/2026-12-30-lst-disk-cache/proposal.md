## Why

The spike (CORE_0026) showed that parsed sources survive a round-trip through disk. `atunko run` still parses in every
new process: without a daemon, on a daemon's first request, and in workspace runs.

## What Changes

- `ProjectSourceParser` saves what it parsed and loads it again for an unchanged project (CORE_0028 to CORE_0028.3).
  Every front end uses that parser, so `run`, the daemon, the TUI and the Web UI all benefit.
- On by default, off with the existing `atunko.lst.cache.disabled` property.

## Capabilities

### New Capabilities

- `lst-disk-cache`: reuse of parsed sources across processes.

### Modified Capabilities

<!-- none -->

## Impact

- `atunko-core`: `LstStore`, and `ProjectSourceParser` consults it. The daemon forwards the disable property.
- Disk: one entry per project under the cache directory, holding source code, owner-only.
- Docs: `cli.adoc`.
