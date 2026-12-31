package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.lang.ref.SoftReference;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Session-lifetime in-memory cache of {@link ParsedSources}, keyed by project directory. Parsing dominates
 * recipe-execution cost, so long-lived sessions (TUI, Web UI) parse each project once and re-parse only when its
 * inputs actually changed.
 *
 * <p>Staleness is detected by fingerprinting the parser's inputs: every file under {@link ProjectInfo#files()}
 * and every build file as (size, mtime, content CRC), plus every classpath entry as (size, mtime) — a rebuilt
 * dependency jar changes recipe output just like an edited source. Any difference (modified, added or removed file)
 * discards the entry and re-parses the whole project; the fingerprint walk costs a fraction of a parse that costs
 * seconds to minutes. Per-file re-parse is deliberately not attempted: Java sources resolve types across files, so
 * splicing a single re-parsed file into a cached list is not sound.
 *
 * <p>A project whose build files changed since it was scanned is scanned again first.
 *
 * <p>Entries hold their sources via {@link SoftReference}, so under memory pressure the GC reclaims cached LSTs and
 * the next {@link #get} re-parses instead of the JVM running out of heap. Concurrent callers for the same project
 * share a single parse.
 *
 * <p>Disabled via system property {@code atunko.lst.cache.disabled=true} (or the explicit constructor), in which case
 * every call delegates straight to the parser and nothing is stored.
 */
@Requirements({"atunko:CORE_0018"})
public class ParsedSourcesCache {

    /** System property that disables caching entirely when set to {@code true}. */
    public static final String DISABLE_PROPERTY = "atunko.lst.cache.disabled";

    private record Entry(ProjectInfo info, InputFingerprint fingerprint, SoftReference<ParsedSources> parsed) {}

    /** What a caller passed in, and what became of it once the build had changed. */
    private record Scan(ProjectInfo requested, ProjectInfo current) {}

    private final ConcurrentHashMap<Path, Scan> scans = new ConcurrentHashMap<>();
    private final ProjectScanner scanner;
    private final ProjectSourceParser parser;
    private final boolean enabled;
    private final ConcurrentHashMap<Path, Entry> entries = new ConcurrentHashMap<>();

    public ParsedSourcesCache(ProjectSourceParser parser) {
        this(parser, !Boolean.getBoolean(DISABLE_PROPERTY));
    }

    public ParsedSourcesCache(ProjectSourceParser parser, boolean enabled) {
        this(parser, enabled, dir -> ScanCache.scan(dir, ProjectScannerFactory.detect(dir)));
    }

    ParsedSourcesCache(ProjectSourceParser parser, boolean enabled, ProjectScanner scanner) {
        this.parser = parser;
        this.enabled = enabled;
        this.scanner = scanner;
    }

    @Requirements({"atunko:CORE_0018.2"})
    public ParsedSources get(ProjectEntry entry) {
        return get(entry.projectDir(), entry.info());
    }

    /**
     * Returns the parsed sources for the project, from cache when its inputs are unchanged since the last parse,
     * otherwise freshly parsed. A cached entry is only served for the same {@link ProjectInfo} it was parsed with —
     * a re-scan that changes classpath or source dirs invalidates it like a file change does.
     */
    @Requirements({"atunko:CORE_0018", "atunko:CORE_0018.1", "atunko:CORE_0018.3"})
    public ParsedSources get(Path projectDir, ProjectInfo scanned) {
        Path key = projectDir.toAbsolutePath().normalize();
        ProjectInfo info = upToDate(key, scanned);
        if (!enabled) {
            return parser.parseWithCapabilities(projectDir, info);
        }
        InputFingerprint current = fingerprint(info);
        // compute() serializes callers per key: two sessions hitting the same cold project share one parse
        // instead of racing check-then-put into two. The holder keeps a strong reference so the soft one
        // cannot be reclaimed between compute() returning and this method returning.
        ParsedSources[] result = new ParsedSources[1];
        entries.compute(key, (k, cached) -> {
            if (cached != null
                    && cached.info().equals(info)
                    && cached.fingerprint().equals(current)) {
                result[0] = cached.parsed().get();
                if (result[0] != null) {
                    return cached;
                }
            }
            result[0] = parser.parseWithCapabilities(projectDir, info);
            return new Entry(info, current, new SoftReference<>(result[0]));
        });
        return result[0];
    }

    /**
     * The description the last {@link #get} for this project parsed with, which is newer than {@code scanned} when a
     * build file changed since.
     */
    public ProjectInfo parsedWith(Path projectDir, ProjectInfo scanned) {
        Scan scan = scans.get(projectDir.toAbsolutePath().normalize());
        return scan != null && scan.requested().equals(scanned) ? scan.current() : scanned;
    }

    /** Callers keep the description of a project for a whole session, while a recipe may well change its build. */
    @Requirements({"atunko:CORE_0025.4"})
    private ProjectInfo upToDate(Path projectDir, ProjectInfo scanned) {
        return scans.compute(projectDir, (dir, last) -> {
                    Scan scan = last != null && last.requested().equals(scanned) ? last : new Scan(scanned, scanned);
                    boolean stale = scan.current().scanInputs().changed()
                            || scan.current().lacksKotlinDir();
                    return stale ? new Scan(scanned, scanner.scan(dir)) : scan;
                })
                .current();
    }

    private static InputFingerprint fingerprint(ProjectInfo info) {
        InputFingerprint.Builder builder = InputFingerprint.builder();
        for (Path file : info.files()) {
            builder.file(file, true);
        }
        for (Path buildFile : info.buildFiles()) {
            builder.file(buildFile, true);
        }
        for (Path entry : Stream.concat(info.classpath().stream(), info.compiledDirs().stream())
                .toList()) {
            builder.fileOrTree(entry, false);
        }
        return builder.build();
    }
}
