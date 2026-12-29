## Context

`META-INF/rewrite/*.yml` and `classpath.tsv.gz` are found by OpenRewrite through a class path
scan, so each library may have its own copy with the same name. A single JAR can hold only one.

## Decisions

- **Duplicates reach the merge only for paths that are merged.** `META-INF/services/**` and
  the merged `META-INF/rewrite` files use `INCLUDE`; everything else keeps the default, where
  the first copy wins.
- **YAML files are joined as separate documents.** OpenRewrite reads all documents in a file.
- **Type tables are joined into one table with one header row.** OpenRewrite skips only the
  first row of the file. An artifact that is present in two tables is harmless, since
  OpenRewrite writes each artifact once.
- **`recipes.csv` is not merged.** The files have different columns, and Atunko does not read
  them.
- **The test runs against the built JAR**, in its own test task, because the unit tests run with
  the separate libraries and can't see the problem.

- **The frontend is always built for production**, not only in the release workflows.
  Otherwise a locally built JAR would behave differently from a released one. Gradle skips the
  step when nothing changed.

## Risks

- The merge holds the compressed type tables (about 11 MB) in memory during the build.
