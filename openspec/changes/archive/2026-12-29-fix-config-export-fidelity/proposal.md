# Proposal

## Why

An exported Maven/Gradle configuration does not reproduce the run it came from. Recipe options are dropped, the
recipe modules that provide the recipes are not declared, and the plugin versions are stale constants.

## What Changes

- Recipe options are exported as a declarative recipe in `rewrite.yml`, which the build snippet activates.
- The build snippet declares the recipe modules the selected recipes come from, with the versions Atunko bundles.
- Plugin versions come from the version catalog: Gradle plugin `7.39.0`, Maven plugin `6.46.1`, the newest releases
  whose OpenRewrite core is on Maven Central. Renovate is capped there.
- `atunko config export` gains `--rewrite-yml <path>`.
- Fixes `atunko config export` printing nothing: the output writer was never flushed.
- **BREAKING**: export with options now yields two documents; export of an entry with `exclude` fails.

## Capabilities

### New Capabilities

- `config-export`: what an exported Maven/Gradle configuration contains (CORE_0009.x)

### Modified Capabilities

None. The TUI and Web export requirements (TUI_0001.21-23, WEB_0001.17) are unchanged.

## Impact

`ConfigExportService` and `ConfigExportCommand`, a build-time recipe-module index in `atunko-core`,
`gradle/libs.versions.toml`, `.github/renovate.json5`, reqstool files and `cli.adoc`.
