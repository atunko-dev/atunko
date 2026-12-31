package io.github.atunkodev.daemon;

import io.github.atunkodev.core.project.ParsedSources;
import io.github.atunkodev.core.project.ParsedSourcesCache;
import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.ProjectLoader;
import io.github.atunkodev.core.project.ProjectSourceParser;
import io.github.reqstool.annotations.Requirements;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.openrewrite.SourceFile;

/**
 * One project's scan and parsed sources, held for the daemon's lifetime and renewed only when their inputs change.
 *
 * <p>Uses the same {@link ProjectLoader} and parser as {@code atunko run} does in-process. A daemon that parsed
 * differently would produce different recipe results than {@code --no-daemon}, and "the daemon changes your output"
 * is a far worse bug than a slow run.
 */
@Requirements({"atunko:CORE_0023", "atunko:CORE_0023.9"})
class ProjectSources {

    /** @param fromCache whether nothing had to be parsed for this request */
    record Loaded(List<SourceFile> sources, List<String> warnings, boolean fromCache) {}

    private final Path projectRoot;
    private final ParsedSourcesCache cache = new ParsedSourcesCache(new ProjectSourceParser(), true);

    private @Nullable ProjectInfo project;

    /** Keeps what the cache itself only holds softly: reusing it is what the daemon is for. */
    private @Nullable ParsedSources held;

    ProjectSources(Path projectRoot) {
        this.projectRoot = projectRoot;
    }

    synchronized Loaded get() {
        if (project == null || needsNewScan(project)) {
            project = ProjectLoader.load(projectRoot);
        }
        ParsedSources parsed = cache.get(projectRoot, project);
        boolean fromCache = parsed == held;
        held = parsed;
        List<String> warnings = new ArrayList<>();
        if (project.warning() != null) {
            warnings.add(project.warning());
        }
        warnings.addAll(cache.parsedWith(projectRoot, project).sourceWarnings(projectRoot));
        return new Loaded(parsed.sources(), warnings, fromCache);
    }

    /** Without a usable build at the last request there may be one by now, and no file to tell it by. */
    private static boolean needsNewScan(ProjectInfo project) {
        return project.wholeDirectory() || project.scanInputs().changed();
    }
}
