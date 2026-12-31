package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkippedSourcesTest {

    @TempDir
    Path dir;

    @Test
    @SVCs({"atunko:SVC_CORE_0030"})
    void countsGroovyAndUnreachableKotlinButNoBuildScripts() throws IOException {
        write("src/main/java/a/A.java");
        write("src/test/groovy/a/ASpec.groovy");
        write("tools/B.kt");
        write("build.gradle");
        write("settings.gradle.kts");
        write("build/generated/C.kt");
        write("other/build.gradle.kts");
        write("other/src/main/kotlin/D.kt");

        ProjectInfo info = new ProjectInfo(List.of(), List.of(dir.resolve("src/main/java")));

        assertThat(info.sourceWarnings(dir))
                .satisfiesExactly(
                        w -> assertThat(w).startsWith("Skipped 1 Groovy source file(s)"),
                        w -> assertThat(w).startsWith("Skipped 1 Kotlin source file(s)"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0031.2"})
    void warnsAboutAMixedProjectThatIsNotBuilt() throws IOException {
        write("A.java");
        write("B.kt");

        assertThat(ProjectInfo.ofDirectory(dir, null).sourceWarnings(dir))
                .singleElement()
                .asString()
                .startsWith("No compiled classes found");

        write("target/classes/application.properties");

        assertThat(ProjectInfo.ofDirectory(dir, null).sourceWarnings(dir)).hasSize(1);

        write("target/classes/A.class");

        assertThat(ProjectInfo.ofDirectory(dir, null).sourceWarnings(dir)).isEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0030"})
    void saysNothingAboutAJavaProject() throws IOException {
        write("A.java");
        write("build.gradle.kts");

        assertThat(ProjectInfo.ofDirectory(dir, null).sourceWarnings(dir)).isEmpty();
    }

    private void write(String file) throws IOException {
        Path path = dir.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, "");
    }
}
