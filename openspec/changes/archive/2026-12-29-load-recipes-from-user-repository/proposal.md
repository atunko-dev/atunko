# Proposal

## Why

The atunko fat JAR bundles 11 OpenRewrite recipe modules that are under the Moderne Source Available
License (MSAL). As we read the licence (not legal advice), it allows internal use but not
redistribution, so a public atunko release should not contain them.

## What Changes

- **BREAKING** The MSAL modules are no longer bundled: `rewrite-apache`, `-github-actions`, `-hibernate`,
  `-jenkins`, `-joda`, `-logging-frameworks`, `-micrometer`, `-migrate-java`, `-spring`,
  `-static-analysis`, `-testing-frameworks`. The catalog shrinks from about 3,250 recipes to 480 until the
  user configures them.
- Apache-licensed modules stay bundled. Those that only arrived transitively (`rewrite-jackson`,
  `-java-dependencies`, `-openapi`) become direct dependencies.
- A `recipe-modules.yml` file in the atunko config dir lists Maven coordinates (and optionally
  repositories). atunko downloads them with the user's `~/.m2/settings.xml` (mirrors, credentials),
  caches them, and adds their recipes to the catalog for CLI, TUI, web and daemon.
- The build fails if an MSAL artifact reaches the runtime classpath again.

## Capabilities

### New Capabilities

- `recipe-modules`: recipe modules loaded at run time from the user's own Maven repositories
  (CORE_0027 and sub-requirements).

### Modified Capabilities

None.

## Impact

- `gradle/libs.versions.toml`, `atunko-core/build.gradle`, `renovate.json` if it pins the removed modules.
- `atunko-core`: `EnvironmentProvider`, new module config and resolver classes.
- `atunko-daemon`: must not serve a catalog that is stale after a config change.
- No new dependency: resolution uses `rewrite-maven` (Apache 2.0), already bundled.
- `docs/reqstool`, Antora docs, README.
