## Why

The shadow JAR keeps only the first copy of a resource file that several libraries provide.
`mergeServiceFiles()` has no effect, because Shadow's default duplicates strategy drops the
other copies before the merge. Measured on the current build:

- 6 of 3,251 recipes are missing, for example `org.openrewrite.staticanalysis.JavaApiBestPractices`.
- 11 of 12 OpenRewrite type tables are missing. Recipes that compile code against them fail:
  `UpdateGradleWrapper` on a Gradle project stops with "Unable to find classpath resource
  dependencies beginning with: 'develocity-gradle-plugin', …".
- Service registrations of Jackson, Vaadin, Jetty, JLine and OpenRewrite are incomplete.
- `atunko webui` from the JAR answers 404 on every page, because Vaadin's registrations are
  among them. With complete registrations it starts, but in development mode: it installs
  Node.js in the home directory and builds a frontend in the user's project, because the
  build never puts the built frontend into the JAR.

## What Changes

- The shadow JAR merges service registrations, OpenRewrite's declarative YAML files and its
  type tables.
- The frontend is built for production, so the Web UI in the JAR needs no Node.js.
- The Vaadin libraries move from 25.3.7 to 25.4.0, the version of the Vaadin Gradle plugin.
  With different versions the production build fails.
- Tests start the Web UI from the JAR and compare the JAR with the libraries it is
  built from, as part of `build`.

## Capabilities

### New Capabilities

- none

### Modified Capabilities

- `jbang-distribution`: the released JAR is complete (CLI_0006.1) and contains the built
  frontend (CLI_0006.2).

## Impact

- `atunko-cli/build.gradle`: shadow configuration and a `distributionTest` task.
- `atunko-web/build.gradle`: `productionMode`. A build without a cached frontend takes about a
  minute longer and needs Node.js, which Vaadin's plugin installs when it is missing.
- `gradle/libs.versions.toml`: Vaadin 25.4.0.
- No change to Java production code.
