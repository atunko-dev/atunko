package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/**
 * Best-effort capabilities for a project that has not been parsed yet.
 *
 * <p>Parsing only happens when a run is started, but the recipe browser badges inapplicable recipes from the moment it
 * opens. Without a hint every {@code org.openrewrite.maven.*} recipe would be badged "needs Maven" on a Maven project
 * until the user's first run — badges that are wrong in the common case.
 *
 * <p>The hint uses the same signal as {@link ProjectScannerFactory}: a {@code pom.xml} or a Gradle build in the project
 * root. It is replaced wholesale by the real capability set as soon as {@link ProjectSourceParser} has parsed the
 * project, so a build that turns out not to resolve corrects itself on the first run.
 */
@Requirements({"atunko:CORE_0016.3"})
public final class SourceCapabilityHints {

    private SourceCapabilityHints() {}

    /** Capabilities a project directory is expected to yield once parsed. */
    @Requirements({"atunko:CORE_0016.3"})
    public static Set<SourceCapability> forProjectDir(Path projectDir) {
        if (projectDir == null) {
            return Set.of();
        }
        Path dir = projectDir.toAbsolutePath().normalize();
        if (Files.isRegularFile(dir.resolve(MavenPoms.POM))) {
            return Set.of(SourceCapability.MAVEN);
        }
        return GradleProjectScanner.isGradleProject(dir) ? Set.of(SourceCapability.GRADLE) : Set.of();
    }
}
