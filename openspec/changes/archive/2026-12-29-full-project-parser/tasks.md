# Tasks

## 1. reqstool

- [x] 1.1 Add CORE_0025, CORE_0025.1 to CORE_0025.4, CLI_0003.1, CORE_0023.9 and CORE_0024.7 with their SVCs;
      reword CORE_0016.3 and its SVC

## 2. Core: project model and Maven

- [x] 2.1 `ProjectModule` and `SourceSet`; `ProjectInfo` derives its flat accessors from them
- [x] 2.2 Tests first, `@SVCs({"atunko:SVC_CORE_0025.1"})`: multi-module Maven project that was
      never built, with tests and resources, and a non-standard source directory
- [x] 2.3 `MavenProjectScanner` on OpenRewrite's resolver with
      `@Requirements({"atunko:CORE_0025.1"})`

## 3. Core: Gradle build files

- [x] 3.1 Tests first, `@SVCs({"atunko:SVC_CORE_0025.2"})`: a dependency upgrade in
      `build.gradle` and through `gradle.properties`, applied to disk; the fallback without a model
- [x] 3.2 `GradleProjectScanner` reads the build model, `ProjectSourceParser` parses the build
      files, with `@Requirements({"atunko:CORE_0025.2"})`
- [x] 3.3 Hint `GRADLE` in `SourceCapabilityHints` (CORE_0016.3)

## 4. Core: markers and staleness

- [x] 4.1 Tests first, `@SVCs({"atunko:SVC_CORE_0025.3"})`: markers per module and source set, and
      `AddDependency` limited to the module that uses the type
- [x] 4.2 Add the markers with `@Requirements({"atunko:CORE_0025.3"})`
- [x] 4.3 Tests first, `@SVCs({"atunko:SVC_CORE_0025.4"})`: scan again after a build file change
- [x] 4.4 Scan fingerprint in `ParsedSourcesCache` with `@Requirements({"atunko:CORE_0025.4"})`

## 5. CLI and daemon

- [x] 5.1 Tests first, `@SVCs({"atunko:SVC_CLI_0003.1", "atunko:SVC_CORE_0023.9"})`: a recipe
      changing `pom.xml` with and without the daemon, a directory without a build file, and a
      broken build with its warning
- [x] 5.2 Shared project loading in core; use it in `RunCommand` with
      `@Requirements({"atunko:CLI_0003.1"})` and in the daemon with
      `@Requirements({"atunko:CORE_0023.9"})`; remove `JavaSourceParser` and `JavaSourcesCache`

## 6. Wrap-up

- [x] 6.1 Compare with the OpenRewrite Maven and Gradle plugins on sample projects; measure run
      times
- [x] 6.2 Update the Antora pages and `docs/design/lst-caching-daemon.md`
- [x] 6.3 Formatting, full build and `openspec validate --all --strict`
