package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.SourceFile;

class ConfigurationFilesTest {

    @TempDir
    Path project;

    private void file(String path, String content) throws IOException {
        Path file = project.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static String pom(String artifact) {
        return """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>g</groupId>
              <artifactId>%s</artifactId>
              <version>1</version>
            </project>
            """.formatted(artifact);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.5"})
    void configurationOutsideSourceSetsIsParsed() throws IOException {
        file("pom.xml", pom("app"));
        file(".github/workflows/ci.yml", "on: push\n");
        file("docker-compose.yaml", "services: {}\n");
        file("src/main/java/A.java", "class A {}\n");
        file("target/generated.json", "{}\n");
        file(".idea/workspace.xml", "<a/>\n");
        file("examples/other/pom.xml", pom("other"));
        file("examples/other/settings.yml", "a: 1\n");
        file("scripts/Loose.java", "class Loose {}\n");

        ProjectInfo info = new MavenProjectScanner().scan(project);
        List<String> parsed = new ProjectSourceParser()
                .parse(project, info).stream()
                        .map(SourceFile::getSourcePath)
                        .map(path -> path.toString().replace('\\', '/'))
                        .toList();

        assertThat(parsed)
                .containsExactlyInAnyOrder(
                        "pom.xml", ".github/workflows/ci.yml", "docker-compose.yaml", "src/main/java/A.java");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.5"})
    void repositoryInsideAConfigurationDirectoryIsLeftAlone() throws IOException {
        file("pom.xml", pom("app"));
        file(".github/.git", "gitdir: elsewhere\n");
        file(".github/settings.yml", "a: 1\n");

        assertThat(scannedFiles()).containsExactly("pom.xml");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.5"})
    void unreadableDirectoryDoesNotStopTheScan() throws IOException {
        file("pom.xml", pom("app"));
        file(".idea/workspace.xml", "<a/>\n");
        file("data/state.json", "{}\n");
        List<Path> locked = List.of(project.resolve(".idea"), project.resolve("data"));
        locked.forEach(dir -> dir.toFile().setReadable(false, false));
        try {
            // Permissions do not bind a superuser.
            assumeFalse(Files.isReadable(locked.getFirst()));

            assertThat(scannedFiles()).containsExactly("pom.xml");
        } finally {
            locked.forEach(dir -> dir.toFile().setReadable(true, false));
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.5"})
    void savedScanStillListsConfigurationFiles(@TempDir Path cache, @TempDir Path home) throws IOException {
        file("pom.xml", pom("app"));
        file("docker-compose.yaml", "services: {}\n");
        ScanCache scans = new ScanCache(cache, home, Clock.systemUTC());
        List<Path> scanned = scans.cached(project, new MavenProjectScanner()).files();

        ProjectInfo saved = scans.cached(project, directory -> {
            throw new AssertionError("not taken from the saved scan");
        });

        assertThat(saved.files()).isEqualTo(scanned).hasSize(2);
    }

    private List<String> scannedFiles() {
        Path root = ProjectInfo.realPath(project);
        return new MavenProjectScanner()
                .scan(project).files().stream()
                        .map(path -> root.relativize(path).toString().replace('\\', '/'))
                        .toList();
    }
}
