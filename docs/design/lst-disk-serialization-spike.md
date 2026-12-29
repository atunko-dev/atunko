# Saving LSTs to disk: spike results

Tracks #11. Requirements CORE_0026, CORE_0026.1, CORE_0026.2.

## Result

It works. Every source file loaded in a new JVM with the same path, printed text and types. This replaces the
conclusion in [`lst-caching-serialization-superseded.md`](lst-caching-serialization-superseded.md).

What made it work (`LstCodec`):

- Serialize fields, not getters.
- Keep OpenRewrite's own `@JsonCreator` constructors (`JavaType` needs them to restore cycles) and use the widest
  constructor for classes without one.
- Write `Path` as a string. Jackson's default turns relative source paths into absolute file URIs.
- One document for the whole project, so shared types are stored once.
- A large thread stack, because LSTs nest deeply.

## Numbers

4 cores, 15 GB, Java 25, OpenRewrite 8.90.4, real compile classpath. Parse is one cold run in the measuring JVM.
Load is measured in a new JVM and excludes JVM startup. Sizes are MB (10^6 bytes).

One document, SMILE+gzip (the best choice):

| Sources | Parse | Load | Speed-up | Write | Size |
|---|---|---|---|---|---|
| `atunko-core` main, 53 files | 2.3-2.4 s | 0.9-1.2 s | 2-2.5x | 0.2 s | 1.1 MB |
| all modules, main and test, 189 files | 5.8-6.0 s | 1.2-1.5 s | 4-5x | 0.6 s | 4.5 MB |

Other variants for the 189 files (one run):

| Encoding | Layout | Load | Size |
|---|---|---|---|
| JSON | one document | 1.4-1.7 s | 63.9 MB |
| SMILE | one document | 1.2-1.5 s | 12.9 MB |
| SMILE+gzip | file per source | 9.5-9.9 s | 90.9 MB |
| JSON | file per source | 13-15 s | 1895 MB |

## Go/no-go

Proposed bar: everything round-trips, loading is at least 3 times faster than parsing, under 100 MB for
`atunko-core`.

- Round-trip: met.
- Size: met by a wide margin.
- Speed: **not met for `atunko-core` alone** (2-2.5x), met for the larger set (4-5x). Load barely grows with size, so
  most of it looks like fixed start-up cost.

Recommendation: go, with one document per project.

## Open before building a cache

- One file per source is too large and slow, so a changed file means rewriting the whole document. Partial
  re-parse would need another design.
- A cache key needs the classpath, so the build scan (not measured here) still runs, or needs its own caching.
- Only a plain Java, Maven, XML, YAML, JSON and Properties set was tested. Kotlin, Groovy and Gradle trees were not.
- The codec depends on OpenRewrite internals, so saved files must be keyed by OpenRewrite version.

## Reproduce

```bash
./gradlew :atunko-core:measureLst
./gradlew :atunko-core:measureLst -PlstSources=<dirs> -PlstClasspath=<jars>
```
