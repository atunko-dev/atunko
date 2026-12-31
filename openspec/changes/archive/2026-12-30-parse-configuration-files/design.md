## Decisions

- Only configuration formats, never code: code outside a source set has no classpath.
- Nested builds and repositories are skipped, so that a run cannot change another project.
- `.gitignore` is not consulted; that would make parsing depend on git.
- Kotlin and Groovy parsing is not included: Kotlin adds a large compiler to the released JAR.
