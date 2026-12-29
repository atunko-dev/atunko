package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.engine.ChangeApplier;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Parses, changes and applies on disk, because the defect only shows when parser and applier are combined. */
@SVCs({"atunko:SVC_CORE_0024.1"})
class ProjectRelativePathsTest {

    private static final RecipeExecutionEngine ENGINE = new RecipeExecutionEngine();

    @TempDir
    Path workDir;

    private Path projectDir;

    @BeforeEach
    void createProjectDir() throws IOException {
        projectDir = Files.createDirectories(workDir.resolve("project"));
    }

    private static Path writeSource(Path sourceDir) throws IOException {
        Files.createDirectories(sourceDir);
        return Files.writeString(sourceDir.resolve("A.java"), "import java.util.Map;\n\nclass A {}\n");
    }

    private void run(Path openedAs, ProjectInfo info) {
        List<org.openrewrite.SourceFile> sources = new ProjectSourceParser().parse(openedAs, info);
        new ChangeApplier()
                .apply(
                        openedAs,
                        ENGINE.execute("org.openrewrite.java.RemoveUnusedImports", sources)
                                .changes());
    }

    private void assertOnlyChanged(Path source) throws IOException {
        assertThat(source).content().doesNotContain("import");
        try (Stream<Path> walk = Files.walk(workDir)) {
            assertThat(walk.filter(Files::isRegularFile)
                            .filter(p -> p.toString().endsWith(".java")))
                    .containsExactly(source);
        }
    }

    @Test
    void singleSourceDirectoryAsInAGradleProject() throws IOException {
        Path source = writeSource(projectDir.resolve("src/main/java"));

        run(projectDir, new ProjectInfo(List.of(), List.of(projectDir.resolve("src/main/java"))));

        assertOnlyChanged(source);
    }

    @Test
    void sourceDirectoryOutsideTheProject() throws IOException {
        Path source = writeSource(workDir.resolve("shared/java"));

        run(projectDir, new ProjectInfo(List.of(), List.of(workDir.resolve("shared/java"))));

        assertOnlyChanged(source);
    }

    @Test
    void projectOpenedThroughASymlinkWithCanonicalSourceDirectories() throws IOException {
        Path source = writeSource(projectDir.resolve("src/main/java"));
        Path link = Files.createSymbolicLink(workDir.resolve("link"), projectDir);

        run(link, new ProjectInfo(List.of(), List.of(source.getParent().toRealPath())));

        assertOnlyChanged(source);
    }
}
