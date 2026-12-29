## Context

OpenRewrite marks `Tree` with `@JsonTypeInfo` and `JavaType` with identity ids, but publishes no supported
mapper for LSTs. The earlier attempt failed on getter-based visibility (recursion through `NameTree.names()`)
and on classes without a usable creator.

## Goals / Non-Goals

**Goals:** prove or disprove a faithful round-trip on a multi-file project; get size and load-time numbers.

**Non-Goals:** cache keys, invalidation, eviction, wiring into `run` or the daemon, incremental re-parse,
compatibility of saved files across OpenRewrite versions.

## Decisions

1. **Field-only mapper.** Serialize fields, ignore getters, and use each class's non-synthetic all-fields
   constructor as the creator. This is what worked in the quick test.
2. **Compare encodings.** Measure JSON and Smile (binary), each with and without gzip.
3. **Compare layouts.** One document for the project shares `JavaType` objects across files and should be
   smallest. One file per source allows partial reuse later. Measure both.
4. **Real classpath.** Measure with the project's compile classpath, since types are likely most of the size.
5. **Measurement is a Gradle task**, not a CLI command or a timing assertion in tests.

## Proposed go/no-go

Build the real cache only if all sources round-trip, loading is at least 3 times faster than parsing, and the
saved project is under 100 MB for `atunko-core`.

## Risks / Trade-offs

- The all-fields constructor is not a public contract, so an OpenRewrite upgrade can break it. The round-trip
  test fails when that happens.
- Loading may cost as much as parsing. That is a valid spike result and is written down as such.
