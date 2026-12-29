# Tasks

## 1. Plugin versions (SVC_CORE_0009.3)

- [x] 1.1 Add failing test for the exported plugin versions, annotated `@SVCs({"atunko:SVC_CORE_0009.3"})`
- [x] 1.2 Put both versions in the version catalog, generate the resource, read it in `ConfigExportService`
      (`@Requirements({"atunko:CORE_0009.3"})`); test from 1.1 passes
- [x] 1.3 Cap both plugins in `.github/renovate.json5`; verify with `renovate-config-validator`

## 2. Recipe modules (SVC_CORE_0009.2)

- [x] 2.1 Add failing tests: Gradle and Maven, minimal and full, plus an unknown recipe; `@SVCs({"atunko:SVC_CORE_0009.2"})`
- [x] 2.2 Generate the recipe-to-module index in the `atunko-core` build; tests verify known recipes resolve
- [x] 2.3 Declare modules in the exported snippets (`@Requirements({"atunko:CORE_0009.2"})`); tests pass

## 3. Recipe options (SVC_CORE_0009.1)

- [x] 3.1 Add failing tests: options in `rewrite.yml`, order kept, `exclude` rejected, CLI `--rewrite-yml`;
      `@SVCs({"atunko:SVC_CORE_0009.1"})`
- [x] 3.2 Implement in `ConfigExportService` and `ConfigExportCommand` (`@Requirements({"atunko:CORE_0009.1"})`)
- [x] 3.3 Document in `docs/antora/modules/ROOT/pages/cli.adoc`

## 4. Verification

- [x] 4.1 Export a config with options from a second module; run it with both official plugins on a sample project
- [x] 4.2 `./gradlew spotlessApply build` and `openspec validate --all --strict`
