package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectLoaderTest {

    @TempDir
    Path dir;

    @Test
    @SVCs({"atunko:SVC_CLI_0003.1"})
    void directoryWithoutABuildIsParsedWithoutBuildOutputAndToolDirectories() {
        new TestProject(dir)
                .file("Sample.java", "class Sample {}\n")
                .file("src/main/java/app/build/InPackageBuild.java", "package app.build;\nclass InPackageBuild {}\n")
                .file("config.yml", "key: value\n")
                .file("build/Generated.java", "class Generated {}\n")
                .file("module/target/Generated.java", "class Generated {}\n")
                .file("node_modules/x/package.json", "{}\n")
                .file(".idea/misc.xml", "<project/>\n");

        ProjectInfo info = ProjectLoader.load(dir);

        assertThat(info.warning()).isNull();
        assertThat(new ProjectSourceParser().parse(dir, info))
                .extracting(s -> s.getSourcePath().toString())
                .containsExactlyInAnyOrder("Sample.java", "src/main/java/app/build/InPackageBuild.java", "config.yml");
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0003.1"})
    void unreadableBuildIsParsedWithAWarningNamingTheCause() {
        new TestProject(dir).file("pom.xml", """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <parent>
                <groupId>com.example.missing</groupId>
                <artifactId>parent</artifactId>
                <version>1.0</version>
              </parent>
              <artifactId>broken</artifactId>
            </project>
            """).file("src/main/java/Sample.java", "class Sample {}\n");

        ProjectInfo info = ProjectLoader.load(dir);

        assertThat(info.warning()).contains("Cannot read the build of").contains("com.example.missing");
        assertThat(new ProjectSourceParser().parse(dir, info))
                .extracting(s -> s.getSourcePath().toString())
                .containsExactlyInAnyOrder("pom.xml", "src/main/java/Sample.java");
    }

    @Test
    void missingDirectoryIsRejected() {
        assertThatThrownBy(() -> ProjectLoader.load(dir.resolve("missing")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
