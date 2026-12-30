## Context

`Recipe.run` returns a `RecipeRun` with the changeset and data tables. OpenRewrite's scheduler
catches an exception, adds a row to `SourcesFileErrors` and, when editing, attaches a
`Markup.Error` marker to the file.

## Decisions

- **Read `SourcesFileErrors`, and `Markup.Error` markers in addition.** The table also has errors of
  the scanning phase. The markers catch recipes that attach an error themselves. The execution
  context's error callback was not used: it also receives problems that a recipe recovers from.
- **Drop all changes of the failed recipe**, not only those to the failing file. A half-applied
  recipe can leave a project that does not compile, and CORE_0024.6 already works this way.
- **Print with `SEARCH_MARKERS_ONLY`**, the rule OpenRewrite's own plugins follow.

## Risks

- A composite recipe that fails on one file in the scanning phase used to look successful and is
  now reported as failed. Its result was incomplete, so this is intended.
- A recipe can warn about many files. The same reason is therefore one warning that names one file
  and the number of others.
