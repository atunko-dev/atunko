## Why

A rebuilt `-SNAPSHOT` JAR has the same version, so a running daemon keeps executing the old code. A
daemon also does not get `atunko.gradle.model-repository`, so a run through it cannot reach a mirror.

## What Changes

- The daemon identity of a snapshot version includes the build (CORE_0023.10).
- The model repository setting is forwarded to a spawned daemon (CORE_0023.11).

## Capabilities

### Modified Capabilities

- `lst-cli-daemon`

## Impact

`atunko-daemon`. `daemon status` shows snapshot versions with a build suffix.
