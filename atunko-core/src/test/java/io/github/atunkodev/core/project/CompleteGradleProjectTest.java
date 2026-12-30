package io.github.atunkodev.core.project;

import static io.github.atunkodev.core.project.TestProject.source;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.engine.ChangeApplier;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.SourceFile;
import org.openrewrite.java.marker.JavaProject;
import org.openrewrite.java.marker.JavaSourceSet;
import org.openrewrite.java.marker.JavaVersion;

class CompleteGradleProjectTest {

    @TempDir
    static Path dir;

    private static TestProject project;
    private static ProjectInfo info;
    private static ParsedSources parsed;

    @BeforeAll
    static void scanAndParse() {
        project = TestProject.gradle(dir);
        info = new GradleProjectScanner().scan(dir);
        parsed = new ProjectSourceParser().parseWithCapabilities(dir, info);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025", "atunko:SVC_CORE_0025.2"})
    void sourcesAndBuildFilesAreParsedOnce() {
        assertThat(parsed.sources())
                .extracting(s -> s.getSourcePath().toString())
                .containsExactlyInAnyOrder(
                        "settings.gradle",
                        "gradle.properties",
                        "gradle/libs.versions.toml",
                        "gradle/wrapper/gradle-wrapper.properties",
                        "lib/build.gradle",
                        "lib/src/main/java/com/example/lib/Files.java",
                        "lib/src/integrationTest/java/com/example/lib/FilesIT.java",
                        "app/build.gradle",
                        "app/src/main/java/com/example/app/App.java");
        assertThat(parsed.capabilities()).contains(SourceCapability.JAVA, SourceCapability.GRADLE);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.2"})
    void dependencyUpgradesAreWrittenToTheBuildFiles(@TempDir Path copy) {
        TestProject target = TestProject.gradle(copy);
        List<RecipeEntry> upgrades =
                List.of(upgrade("commons-io", "commons-io", "2.15.1"), upgrade("junit", "junit", "4.13.2"));

        List<FileChange> changes = new RecipeExecutionEngine()
                .execute(upgrades, parsed.sources())
                .orThrow()
                .changes();
        new ChangeApplier().apply(copy, changes);

        assertThat(changes)
                .extracting(c -> c.path().toString())
                .containsExactlyInAnyOrder("lib/build.gradle", "gradle.properties");
        assertThat(target.read("lib/build.gradle")).contains("'commons-io:commons-io:2.15.1'");
        assertThat(target.read("gradle.properties")).isEqualTo("junitVersion=4.13.2\n");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.2"})
    void withoutTheBuildModelFilesAreParsedButGradleIsNotReported() {
        ProjectInfo withoutModel =
                new GradleProjectScanner(dir.resolve("no-repository").toUri().toString()).scan(dir);

        ParsedSources result = new ProjectSourceParser().parseWithCapabilities(dir, withoutModel);

        assertThat(source(result, "lib/build.gradle")).isNotNull();
        assertThat(result.capabilities()).contains(SourceCapability.JAVA).doesNotContain(SourceCapability.GRADLE);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.3"})
    void filesAreMarkedWithModuleSourceSetAndJavaVersion() {
        SourceFile main = source(parsed, "lib/src/main/java/com/example/lib/Files.java");
        SourceFile integrationTest = source(parsed, "lib/src/integrationTest/java/com/example/lib/FilesIT.java");

        assertThat(main.getMarkers().findFirst(JavaProject.class))
                .get()
                .extracting(JavaProject::getProjectName)
                .isEqualTo("lib");
        assertThat(main.getMarkers().findFirst(JavaVersion.class))
                .get()
                .extracting(JavaVersion::getMajorVersion)
                .isEqualTo(17);
        assertThat(main.getMarkers().findFirst(JavaSourceSet.class))
                .get()
                .extracting(JavaSourceSet::getName)
                .isEqualTo("main");
        assertThat(integrationTest.getMarkers().findFirst(JavaSourceSet.class))
                .get()
                .extracting(JavaSourceSet::getName)
                .isEqualTo("integrationTest");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.3"})
    void dependencyIsAddedOnlyToTheModuleThatUsesTheType() {
        RecipeEntry addDependency = new RecipeEntry(
                "org.openrewrite.gradle.AddDependency",
                Map.of(
                        "groupId", "org.apache.commons",
                        "artifactId", "commons-lang3",
                        "version", "3.12.0",
                        "onlyIfUsing", "org.apache.commons.io.IOUtils"),
                null);

        List<FileChange> changes = new RecipeExecutionEngine()
                .execute(List.of(addDependency), parsed.sources())
                .orThrow()
                .changes();

        assertThat(changes).extracting(c -> c.path().toString()).containsExactly("lib/build.gradle");
        assertThat(changes.getFirst().after()).contains("implementation \"org.apache.commons:commons-lang3:3.12.0\"");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.2"})
    void scanningWritesNothingButGradlesOwnFilesIntoTheProject() throws Exception {
        try (var files = java.nio.file.Files.list(dir)) {
            assertThat(files.map(p -> p.getFileName().toString()))
                    .isSubsetOf("settings.gradle", "gradle.properties", "gradle", "lib", "app", ".gradle", "build");
        }
        assertThat(project.read("settings.gradle")).startsWith("rootProject.name");
    }

    private static RecipeEntry upgrade(String group, String artifact, String version) {
        return new RecipeEntry(
                "org.openrewrite.gradle.UpgradeDependencyVersion",
                Map.of("groupId", group, "artifactId", artifact, "newVersion", version),
                null);
    }
}
