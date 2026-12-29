## Context

`ProjectInfo` is a flat set of directories plus one classpath. The Gradle scanner fills it from
the `IdeaProject` tooling model, and the Maven scanner runs `mvn`. `ProjectSourceParser` parses
everything below the directories in one go per file type. The CLI and the daemon bypass all of
this and use `JavaSourceParser`.

This change builds on `fix-recipe-run-correctness` (CORE_0024), which made paths relative to the
project directory.

## Goals / Non-Goals

**Goals**

- The same recipe gives the same result from every front end.
- Results match OpenRewrite's own plugins for ordinary Java projects.
- Nothing is written into the project by scanning it.

**Non-Goals**

- Kotlin and Groovy sources; other repository files.
- Re-parsing single files.

## Decisions

1. **`ProjectInfo` becomes a list of modules.** A `ProjectModule` has a directory, its
   source sets, including custom ones such as `integrationTest`, and its markers. A `SourceSet` has a name, Java directories, resource
   directories and a classpath. The existing constructors stay and describe a single unnamed
   module, which keeps callers without a build tool simple. `sourceDirs()`, `classpath()` and the
   other accessors are derived.

2. **Java is still parsed in one call for the whole project**, on the union of all classpaths.
   Sources of one module can then use types of another without either being compiled. Parsing per
   module, as the plugins do, needs compiled siblings. The cost is that two modules using
   different versions of a library see only one of them. Classes with the same name in two modules
   can't be told apart in one call, so the duplicates are parsed in further rounds.

3. **Maven classpaths come from OpenRewrite's resolver.** `MavenParser` already resolves all poms
   with their siblings. The jars are taken from the local repository, or downloaded, by
   OpenRewrite's `MavenArtifactDownloader`. In a trial with two modules that were never built,
   `mvn dependency:build-classpath` failed, while this approach resolved both in 1.3 seconds. The
   user's `settings.xml` is read for mirrors and credentials.
   *Alternative*: keep `mvn` and add `compile` to the call. Rejected: it writes to `target`,
   requires the project to compile, and still needs an installation.
   A dependency that cannot be fetched is left off the classpath. Types from it are then
   unknown, but the project is still parsed.

4. **The Gradle model comes from OpenRewrite's tooling plugin**, requested through an init script.
   The script OpenRewrite ships takes the latest snapshot version from three repositories
   including the local one. Atunko uses its own script, pinned to the OpenRewrite version it
   bundles and to Maven Central, with the system property `atunko.gradle.model-repository` for a
   mirror. If the model cannot be read, build files are parsed without it the `GRADLE`
   capability is not reported, and a warning names the cause. rewrite-gradle 8.90.4 has no recipe
   that upgrades a version catalog; catalogs are parsed so that text and TOML recipes work.

5. **Markers.** `JavaProject` and `JavaVersion` on all files of a module, `JavaSourceSet` on files
   of a source set, `GradleProject` and `GradleSettings` on the build files. A marker whose data
   is unknown is left out. The code style of Java, Gradle and XML files is detected, since the
   plugins do so and new imports would otherwise be laid out differently. Poms and Gradle files
   among a module's resources are data, not part of the build.

6. **Scans go stale with their inputs.** A scan records a fingerprint of the build files it
   depends on. `ParsedSourcesCache`, which every long-lived front end goes through, scans again
   when it no longer matches. Without this, running a dependency upgrade twice in one session
   would work from the old build model.

7. **The CLI falls back, visibly.** A directory without build files is parsed as before, now with
   all supported file types and without build output, hidden and `node_modules` directories. If
   scanning a project fails, the same fallback is used and a warning names the cause. The daemon
   sends the warning back in its result. The TUI and Web UI keep showing scan failures as errors.

## Risks / Trade-offs

- [Slower first `atunko run` on Gradle projects] → The daemon keeps scan and trees; `--no-daemon`
  pays each time. Measured before release and stated in the pull request.
- [More files parsed means more changes than before from the same command] → Intended. The dry
  run in TUI and Web UI shows them.
- [Private repositories that need Maven extensions] → Jars missing from the local repository stay
  unresolved. After one ordinary Maven build they are found there.

## Migration Plan

One pull request on top of `fix-recipe-run-correctness`. Rollback is a revert.

## Open Questions

- none
