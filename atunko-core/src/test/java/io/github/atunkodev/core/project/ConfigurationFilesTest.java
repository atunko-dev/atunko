package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
}
