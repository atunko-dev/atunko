## Context

`ParsedSourcesCache` holds trees per process. The build scan runs in every process and is not covered here.

## Decisions

1. **Cache inside the parser.** One place serves every front end and the in-memory cache stays as it is.
2. **Save before marking.** Build, git, classpath-type and style markers are applied after loading, so they are never
   stale and the large classpath markers are not stored.
3. **Content-addressed entry.** The key hashes file contents, classpath stamps, the jar stamps of atunko and
   OpenRewrite, and the Java version. One entry per project; writing a new one removes the old.
4. **Unresolved poms are not saved.** Resolution depends on repositories, not only on files.

## Risks / Trade-offs

- A first run pays for hashing and writing (about 0.7 s for 204 files).
- A project with one unresolvable pom never benefits.
- Entries of abandoned projects are not evicted.
- Reading an entry instantiates the classes it names, hence the owner-only directory.
