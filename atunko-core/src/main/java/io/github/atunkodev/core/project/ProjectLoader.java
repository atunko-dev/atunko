package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.nio.file.Files;
import java.nio.file.Path;

/** Describes a project directory for a run that should go ahead with whatever can be learned about it. */
@Requirements({"atunko:CORE_0025", "atunko:CLI_0003.1"})
public final class ProjectLoader {

    private ProjectLoader() {}

    /**
     * Scans the project's build. A directory without one, or whose build cannot be read, is described by its files
     * alone; the second case comes with a {@linkplain ProjectInfo#warning() warning}.
     */
    public static ProjectInfo load(Path projectDir) {
        if (!Files.isDirectory(projectDir)) {
            throw new IllegalArgumentException("Not a valid directory: " + projectDir);
        }
        if (!ProjectScannerFactory.hasBuild(projectDir)) {
            return ProjectInfo.ofDirectory(projectDir, null);
        }
        try {
            return ScanCache.scan(projectDir, ProjectScannerFactory.detect(projectDir));
        } catch (RuntimeException e) {
            return ProjectInfo.ofDirectory(
                    projectDir,
                    "Cannot read the build of " + projectDir + ", continuing without dependency information: "
                            + GradleProjectScanner.rootCause(e));
        }
    }
}
