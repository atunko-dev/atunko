## Why

Atunko keeps its own run engine so that a parsed tree (LST) can be stored and reused (#11). Today reuse only
lasts as long as a process (`ParsedSourcesCache`, CORE_0018, and the daemon, CORE_0023). Disk storage was
dropped as infeasible (`docs/design/lst-caching-serialization-superseded.md`). A later quick test round-tripped
one file each of Java, Maven, XML, YAML, JSON and Properties with a custom Jackson mapper, so that conclusion
looks wrong. One Java class took 4.5 MB, so size and speed on a real project decide whether it is worth building.

## What Changes

- Add an `LstCodec` in `atunko-core` that writes parsed sources to a file and reads them back (CORE_0026).
- Test that loaded LSTs print, type and behave like freshly parsed ones (CORE_0026.1).
- Add a measurement that reports parse, write and load time and size for a project (CORE_0026.2), run it on
  Atunko's own `atunko-core`, and record the numbers with a go/no-go in `docs/design/`.

New code only. Nothing calls the codec, so `run`, the TUI, the web UI and the daemon behave as before.

## Capabilities

### New Capabilities

- `lst-disk-serialization`: round-trip of parsed sources through a file, plus its measurement
  (CORE_0026, CORE_0026.1, CORE_0026.2).

### Modified Capabilities

<!-- none -->

## Impact

- `atunko-core`: new package `io.github.atunkodev.core.lst`, its tests, and a `measureLst` Gradle task.
- Dependencies: none new in practice. `rewrite-core` already depends on Jackson Smile and parameter-names.
- Docs: a design note only. Nothing user-facing, so Antora is unchanged.
