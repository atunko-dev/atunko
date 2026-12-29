## Why

Whether a recipe finds anything depends on which files Atunko parses and what it knows about
them. Today that differs between front ends and misses much of a normal project:

- `atunko run`, and the daemon with it, parse only `.java` files, without a classpath. A Spring
  Boot 3 upgrade changed one import and left `pom.xml` and `application.properties` alone.
- For Maven projects, only `src/main/java` of the root module is parsed. Tests, resources and
  every submodule are skipped. The scan also needs a Maven installation, and it fails on a
  multi-module build that was never installed, because `dependency:build-classpath` looks for
  the sibling modules in the repository.
- Gradle build files are never parsed, so no `org.openrewrite.gradle.*` recipe can work.
- Parsed files do not say which module and source set they belong to. Recipes such as
  `AddDependency` need that, so compared with the OpenRewrite Maven plugin on the same project,
  Atunko did not add a dependency that the plugin added.

## What Changes

- One parser for the CLI, daemon, TUI and Web UI. `JavaSourceParser` is removed.
- Maven: main and test sources and resources of all modules. Classpaths come from OpenRewrite's
  own dependency resolution, so neither a Maven installation nor a prior build is needed.
- Gradle: `build.gradle(.kts)`, `settings.gradle(.kts)`, version catalogs, `gradle.properties`
  and the wrapper files are parsed, together with OpenRewrite's Gradle build model.
- Every file is marked with its module, source set, Java version and code style, as
  OpenRewrite's own plugins do.
- Files keep their encoding, byte order mark and binary content when changes are written.
- When a build file changes, for example because a recipe changed it, the project is scanned
  again before the next run. Until now a session kept the first scan.
- `atunko run` on a directory without a build file, or whose build cannot be read, parses the
  files it finds without a classpath. In the second case it prints a warning, as
  it does when OpenRewrite's Gradle model cannot be loaded.

Out of scope: Kotlin and Groovy sources, files outside source sets that are not build files (such
as `.github/workflows`), and saving parsed trees to disk (CORE_0026).

## Capabilities

### New Capabilities

- `project-parsing`: which files are parsed, for which modules, and how they are marked
  (CORE_0025 and sub-requirements).

### Modified Capabilities

- `cli-recipe-execution`: the run command parses the complete project (CLI_0003.1).
- `recipe-execution`: changed files keep their encoding (CORE_0024.7).
- `lst-cli-daemon`: the daemon uses the same scan and parser as the CLI (CORE_0023.9).

The wording of CORE_0016.3 changes: Gradle support is now hinted before the first parse, as Maven
support is.

## Impact

- `atunko-core`: `ProjectInfo` describes modules and source sets, both scanners,
  `ProjectSourceParser`, `ParsedSourcesCache`, `SourceCapabilityHints`.
- `atunko-daemon`: `JavaSourcesCache` is replaced. `atunko-cli`: `RunCommand`.
- `atunko run` now evaluates the project's Gradle build, as the TUI already does. The first run
  gets slower, and later runs through the daemon skip the scan.
- Reading the Gradle model downloads OpenRewrite's Gradle model plugin and its dependencies into
  Gradle's cache on first use. The project itself is not changed.
- New dependencies: `rewrite-toml`, already present through other modules, and
  `org.openrewrite.gradle.tooling:model`.
