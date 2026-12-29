package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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

    @Test
    @SVCs({"atunko:SVC_CORE_0025.3"})
    void newImportFollowsTheImportLayoutOfTheProject() {
        new TestProject(dir)
                .file("org/acme/Old.java", "package org.acme;\n\npublic class Old {}\n")
                .file("Sample.java", """
                    import java.util.List;
                    import org.acme.Old;

                    class Sample {
                        List<Old> list;
                    }
                    """);
        RecipeEntry changeType = new RecipeEntry(
                "org.openrewrite.java.ChangeType",
                Map.of("oldFullyQualifiedTypeName", "org.acme.Old", "newFullyQualifiedTypeName", "com.acme.New"),
                null);

        var sources = new ProjectSourceParser().parse(dir, ProjectLoader.load(dir));
        var changes = new RecipeExecutionEngine()
                .execute(List.of(changeType), sources)
                .orThrow()
                .changes();

        assertThat(changes)
                .filteredOn(c -> c.path().equals(Path.of("Sample.java")))
                .singleElement()
                .extracting(FileChange::after)
                .asString()
                .startsWith("import com.acme.New;\nimport java.util.List;\n");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025"})
    void classesOfTheSameNameInDifferentModulesAreAllUnderstood() {
        String application = """
            package app;

            import java.util.List;
            import java.util.Map;

            class Application {
                List<Shared> list;
            }
            """;
        new TestProject(dir)
                .file("a/src/main/java/app/Application.java", application)
                .file("b/src/main/java/app/Application.java", application)
                .file("c/src/main/java/app/Shared.java", "package app;\n\nclass Shared {}\n");

        var sources = new ProjectSourceParser().parse(dir, ProjectLoader.load(dir));
        var changes = new RecipeExecutionEngine()
                .execute("org.openrewrite.java.RemoveUnusedImports", sources)
                .changes();

        assertThat(sources).hasSize(3);
        assertThat(changes)
                .hasSize(2)
                .allSatisfy(c -> assertThat(c.after())
                        .contains("import java.util.List;")
                        .doesNotContain("import java.util.Map;"));
    }
}
