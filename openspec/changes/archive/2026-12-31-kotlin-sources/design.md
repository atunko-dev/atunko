## Decisions

- The types of the other language come from the class directories of the project's own build
  (`target/classes`, `build/classes`), as compiling them in atunko would fail on mixed sources.
  Only for projects with Kotlin, so Java-only runs are unchanged. They are part of the cache keys.
- `src/*/kotlin` counts as a source directory, as the build model may not list it.
- Skipped files are looked for in the whole project, on every run.

## Risks / Trade-offs

- Compiled classes can be stale or in a custom directory; the user guide says to rebuild.
- Java recipes may not handle Kotlin well.
