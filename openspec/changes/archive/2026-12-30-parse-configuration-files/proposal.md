## Why

Only source sets and build files are parsed, so recipes for CI workflows and other configuration,
such as those of rewrite-github-actions, find nothing to change.

## What Changes

A scanned Maven or Gradle project also parses its configuration files outside the source sets
(CORE_0025.5).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `project-parsing`: CORE_0025.5.

## Impact

`ProjectInfo` and both scanners. The parse cache fingerprints the same files.
