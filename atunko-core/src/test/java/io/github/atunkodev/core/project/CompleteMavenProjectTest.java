package io.github.atunkodev.core.project;

import static io.github.atunkodev.core.project.TestProject.source;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Files;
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
import org.openrewrite.java.tree.J;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.xml.tree.Xml;

class CompleteMavenProjectTest {

    @TempDir
    static Path dir;

    private static ProjectInfo info;
    private static ParsedSources parsed;

    @BeforeAll
    static void scanAndParse() {
        TestProject.maven(dir);
        info = new MavenProjectScanner().scan(dir);
        parsed = new ProjectSourceParser().parseWithCapabilities(dir, info);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025", "atunko:SVC_CORE_0025.1"})
    void everySourceResourceAndPomOfAllModulesIsParsedOnce() {
        assertThat(parsed.sources())
                .extracting(s -> s.getSourcePath().toString())
                .containsExactlyInAnyOrder(
                        "pom.xml",
                        "lib/pom.xml",
                        "lib/src/main/java/com/example/lib/Files.java",
                        "lib/src/main/resources/lib.properties",
                        "lib/src/main/resources/template/pom.xml",
                        "lib/src/test/java/com/example/lib/FilesTest.java",
                        "lib/src/it/java/com/example/lib/FilesIT.java",
                        "app/pom.xml",
                        "app/java/com/example/app/App.java");
        assertThat(parsed.capabilities()).contains(SourceCapability.JAVA, SourceCapability.MAVEN);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.1"})
    void typesOfLibrariesOtherModulesAndGeneratedSourcesAreKnown() {
        assertThat(typesIn("lib/src/main/java/com/example/lib/Files.java")).contains("org.apache.commons.io.IOUtils");
        assertThat(typesIn("lib/src/test/java/com/example/lib/FilesTest.java")).contains("org.junit.Test");
        assertThat(typesIn("app/java/com/example/app/App.java"))
                .contains("com.example.lib.Files", "com.example.lib.Generated");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0016.1"})
    void pomAmongTheResourcesIsNotPartOfTheBuild() {
        SourceFile template = source(parsed, "lib/src/main/resources/template/pom.xml");

        assertThat(template).isInstanceOf(Xml.Document.class);
        assertThat(template.getMarkers().findFirst(MavenResolutionResult.class)).isEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.1"})
    void testDependenciesAreOnlyOnTheTestClasspath() {
        ProjectModule lib = info.modules().stream()
                .filter(m -> m.dir().endsWith("lib"))
                .findFirst()
                .orElseThrow();

        assertThat(jars(lib, SourceSet.MAIN)).containsExactly("commons-io-2.11.0.jar");
        assertThat(jars(lib, SourceSet.TEST)).contains("commons-io-2.11.0.jar", "junit-4.13.1.jar");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.3"})
    void filesAreMarkedWithModuleSourceSetAndJavaVersion() {
        SourceFile test = source(parsed, "lib/src/test/java/com/example/lib/FilesTest.java");
        SourceFile resource = source(parsed, "lib/src/main/resources/lib.properties");
        SourceFile pom = source(parsed, "app/pom.xml");

        assertThat(test.getMarkers().findFirst(JavaProject.class))
                .get()
                .extracting(JavaProject::getProjectName)
                .isEqualTo("lib");
        assertThat(test.getMarkers().findFirst(JavaSourceSet.class))
                .get()
                .extracting(JavaSourceSet::getName)
                .isEqualTo("test");
        assertThat(test.getMarkers().findFirst(JavaVersion.class))
                .get()
                .extracting(JavaVersion::getMajorReleaseVersion)
                .isEqualTo(17);
        assertThat(resource.getMarkers().findFirst(JavaSourceSet.class))
                .get()
                .extracting(JavaSourceSet::getName)
                .isEqualTo("main");
        assertThat(pom.getMarkers().findFirst(JavaProject.class))
                .get()
                .extracting(JavaProject::getProjectName)
                .isEqualTo("app");
        assertThat(pom.getMarkers().findFirst(JavaSourceSet.class)).isEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.3"})
    void dependencyIsAddedOnlyToTheModuleThatUsesTheType() {
        RecipeEntry addDependency = new RecipeEntry(
                "org.openrewrite.maven.AddDependency",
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

        assertThat(changes).extracting(c -> c.path().toString()).containsExactly("lib/pom.xml");
        assertThat(changes.getFirst().after()).contains("<artifactId>commons-lang3</artifactId>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.1"})
    void projectThatCannotBeResolvedIsReportedWithTheReason(@TempDir Path broken) {
        new TestProject(broken).file("pom.xml", """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <parent>
                <groupId>com.example.missing</groupId>
                <artifactId>parent</artifactId>
                <version>1.0</version>
              </parent>
              <artifactId>broken</artifactId>
            </project>
            """);

        assertThatThrownBy(() -> new MavenProjectScanner().scan(broken))
                .hasMessageContaining("pom.xml")
                .hasMessageContaining("com.example.missing");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0025.1"})
    void scanningWritesNothingIntoTheProject() throws Exception {
        try (var files = Files.walk(dir)) {
            assertThat(files.filter(Files::isRegularFile)).hasSize(10);
        }
    }

    private static List<String> typesIn(String path) {
        J.CompilationUnit unit = (J.CompilationUnit) source(parsed, path);
        return unit.getTypesInUse().getTypesInUse().stream()
                .map(Object::toString)
                .toList();
    }

    private static List<String> jars(ProjectModule module, String sourceSet) {
        return module.sourceSets().stream()
                .filter(s -> s.name().equals(sourceSet))
                .flatMap(s -> s.classpath().stream())
                .map(p -> p.getFileName().toString())
                .toList();
    }
}
