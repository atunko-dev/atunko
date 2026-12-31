## Context

A scan depends on more than the files `ScanInputs` lists, which is enough for a running daemon but
not for reuse days later.

## Goals / Non-Goals

Goal: no build tool start for an unchanged project. Non-goal: proving that nothing changed outside
the project.

## Decisions

- The key has two parts. Before scanning: atunko and Java, build files by content, local jars,
  `.mvn`, `buildSrc`, `build-logic`, user settings. Taken before so that an edit during the scan is
  noticed. After scanning: classpath jars by size and time, and which source directories exist.
- 24 hour expiry, the time Gradle trusts a snapshot or version range.
- Same field-based codec and owner-only directory as the saved parses.

## Risks / Trade-offs

- Environment variables, `-P` properties and files read by build scripts are not seen. A stale
  classpath could give wrong types until the expiry. Documented, with a switch to turn it off.
- Listing the project's build files costs a directory walk on every run.
