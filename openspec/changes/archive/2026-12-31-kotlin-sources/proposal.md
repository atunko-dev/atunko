## Why

Kotlin sources are not parsed, and nothing says so. In a mixed project, a Java refactoring leaves
the Kotlin callers behind. See #238.

## What Changes

- `.kt` files are parsed and changed by recipes.
- A run warns about Groovy files, and about a mixed project that has not been built.

## Capabilities

### New Capabilities

- `kotlin-sources`: parse Kotlin and report source files that a run cannot handle.

### Modified Capabilities

None.

## Impact

`atunko-core`, `atunko-cli`, `atunko-daemon`, `atunko-tui`, `atunko-web`, user docs.
`rewrite-kotlin` was already a dependency of `rewrite-gradle`.
