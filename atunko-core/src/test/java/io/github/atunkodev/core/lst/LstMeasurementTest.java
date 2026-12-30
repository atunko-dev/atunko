package io.github.atunkodev.core.lst;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.project.ProjectInfo;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LstMeasurementTest {

    @Test
    @SVCs({"atunko:SVC_CORE_0026", "atunko:SVC_CORE_0026.2"})
    void reportsSizeAndSpeedOfSourcesLoadedInANewProcess(@TempDir Path project, @TempDir Path out) throws IOException {
        Path sources = Files.createDirectories(project.resolve("src/main/java/demo"));
        Files.writeString(sources.resolve("A.java"), "package demo;\n\npublic class A {\n    B b;\n}\n");
        Files.writeString(sources.resolve("B.java"), "package demo;\n\npublic class B {\n    A a;\n}\n");

        LstMeasurement.Report report = LstMeasurement.measure(
                project, new ProjectInfo(List.of(), List.of(project.resolve("src/main/java"))), out);

        assertThat(report.sources()).isEqualTo(2);
        assertThat(report.parseMillis()).isPositive();
        assertThat(report.rows()).hasSize(8).allSatisfy(row -> {
            assertThat(row.faithful()).isTrue();
            assertThat(row.bytes()).isPositive();
            assertThat(row.loadMillis()).isPositive();
        });
        assertThat(report.format()).contains("SMILE+gzip", "FILE_PER_SOURCE");
    }
}
