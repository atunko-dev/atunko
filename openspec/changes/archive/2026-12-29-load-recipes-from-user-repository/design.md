# Design

## Context

See proposal.md. `EnvironmentProvider` scans atunko's runtime classpath and, optionally, user jars
(`--recipe-jar`, one class loader per jar, no dependency resolution). The daemon builds its own
provider through `new RecipeExecutionEngine()`.

## Goals / Non-Goals

**Goals:** no MSAL artifact in anything atunko distributes; opting in is one small file.

**Non-Goals:** Moderne sign-in flows, `--recipe-module` command line flags, resolving version ranges or
"latest", any change to `--recipe-jar`.

## Decisions

1. **Config file, explicit coordinates.** `<config dir>/recipe-modules.yml`:

   ```yaml
   repositories:          # optional, added to those from ~/.m2/settings.xml and Maven Central
     - https://repo.example.com/maven
   modules:
     - org.openrewrite.recipe:rewrite-spring:6.37.1
   ```

   Pinned versions keep runs reproducible. No secrets here: credentials come from `settings.xml`
   `<server>` entries. No file means Apache catalog only, plus a one-line hint in `list` and `search`.
   The docs carry a ready-made file with the versions atunko was tested with.
2. **Resolve with `rewrite-maven`**: a generated POM through `MavenParser`, then
   `MavenArtifactDownloader`. The resulting jar list is remembered per configuration, so later runs are
   offline. Alternative: Maven Resolver, rejected as a second Maven implementation to ship.
3. **One class loader for all resolved jars**, parented on atunko's, because the modules depend on each
   other. Jars whose classes atunko already has are skipped, so bundled `rewrite-core` wins.
4. **Module recipes are classified `USER`**, consistent with CORE_0019: the user supplied them. No new
   source value. A name that is also bundled stays `BUNDLED`.
5. **Failure isolation:** a module that cannot be resolved produces a warning naming it and the cause;
   everything else loads.
6. **Daemon:** the registry entry records a fingerprint of `recipe-modules.yml` at daemon start; a
   client with another fingerprint replaces the daemon, as for a version mismatch.
7. **Guard:** a Gradle check reads the POM licences of the runtime classpath and fails on MSAL.

## Draft requirements

| ID | Title | Text |
|----|-------|------|
| CORE_0027 | No Restricted Modules Bundled | Distributed atunko artifacts shall contain no MSAL-licensed recipe module |
| CORE_0027.1 | Load Configured Modules | Modules listed in `recipe-modules.yml` shall be resolved, with their dependencies, from the user's Maven repositories and settings, and their recipes shall be discoverable and runnable |
| CORE_0027.2 | Module Failure Isolation | An unresolvable module or malformed file shall produce a warning and leave the rest of the catalog usable |
| CORE_0027.3 | Daemon Follows Module Config | A daemon run shall use the current module configuration |

## Risks / Trade-offs

- First run downloads many jars → log a message; later runs use the cache.
- Saved run configs naming MSAL recipes fail until modules are configured → the error names the config file.
- Newer module versions are published only to Moderne's repository and need their subscription → the
  user's choice; atunko just uses the repositories and credentials given.
- A newer module may need a newer `rewrite-core` than atunko ships → load failure reported per module.
