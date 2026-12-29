# Design

## Context

Neither OpenRewrite build plugin accepts recipe options inline; both read them from a declarative recipe in
`rewrite.yml`. The distributed JAR is a shadow JAR, so the module a recipe came from cannot be found at runtime.
`rewrite-gradle-plugin` 7.40.0 and later depend on `rewrite-bom` 8.91.0, which is not on Maven Central.

## Goals / Non-Goals

**Goals:** an export that runs with the official plugins using Maven Central only.

**Non-Goals:** the Web UI never collects recipe options, so there is nothing for it to export. Fixing Atunko's own
run step. Embedding user recipe jars or files in the export.

## Decisions

- **One `rewrite.yml` only when some entry has options.** It defines `io.github.atunkodev.ExportedRecipes` listing
  every entry in order, and the snippet activates that name. Without options the output keeps its current shape.
  Alternative: always emit it; rejected, it adds a file most exports do not need.
- **One returned string.** `rewrite.yml` follows the build snippet after a comment separator that names the file,
  so TUI and Web need no change. The CLI's `--rewrite-yml <path>` writes it to a file and keeps stdout to the
  build snippet.
- **Recipe-to-module index generated at build time** from each bundled recipe module jar and packaged as a resource
  in `atunko-core`. Alternatives: jar location at runtime (lost in the shadow JAR); declare every bundled module
  (downloads all of them, including source-available ones the export does not need).
- **Unknown or user recipes** are still activated, with a comment that their module must be added by hand.
- **`exclude` fails the export.** Neither plugin can exclude a sub-recipe, and ignoring it would run more than the
  user asked for. No Atunko UI writes `exclude`; only hand-written configs are affected.
- **Plugin versions in the version catalog**, written to the same generated resource, with Renovate
  `allowedVersions` caps like the existing OpenRewrite ones.

## Risks / Trade-offs

- [Plugins ship core 8.89.0, Atunko bundles 8.90.4] → recipe modules raise core to their required version, which is
  on Central; verified by running an exported project with each plugin.
- [Source-available recipe modules in an export] → the user resolves them from Central under their licence; Atunko
  redistributes nothing through the export.
