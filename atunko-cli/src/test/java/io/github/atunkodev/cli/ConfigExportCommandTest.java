package io.github.atunkodev.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.testing.CommandLineFixture;
import io.github.reqstool.annotations.SVCs;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigExportCommandTest {

    @TempDir
    Path tempDir;

    private Path writeConfig(String content) throws IOException {
        Path file = tempDir.resolve("run.yaml");
        Files.writeString(file, content);
        return file;
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportGradleOutputsRewriteBlock() throws IOException {
        Path config = writeConfig("version: 1\nrecipes:\n  - name: org.openrewrite.java.cleanup.RemoveUnusedImports\n");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute("config", "export", "--gradle", "--file", config.toString());

        assertThat(exitCode).as("stderr: %s", cli.stderr()).isZero();
        assertThat(cli.stdout()).contains("rewrite {");
        assertThat(cli.stdout()).contains("activeRecipe(");
        assertThat(cli.stdout()).contains("\"org.openrewrite.java.cleanup.RemoveUnusedImports\"");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportMavenOutputsPluginBlock() throws IOException {
        Path config = writeConfig("version: 1\nrecipes:\n  - name: org.openrewrite.java.cleanup.RemoveUnusedImports\n");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute("config", "export", "--maven", "--file", config.toString());

        assertThat(exitCode).as("stderr: %s", cli.stderr()).isZero();
        assertThat(cli.stdout()).contains("<groupId>org.openrewrite.maven</groupId>");
        assertThat(cli.stdout()).contains("<activeRecipes>");
        assertThat(cli.stdout()).contains("<recipe>org.openrewrite.java.cleanup.RemoveUnusedImports</recipe>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportWithoutFormatFlagFails() throws IOException {
        Path config = writeConfig("version: 1\nrecipes:\n  - name: org.openrewrite.java.cleanup.RemoveUnusedImports\n");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute("config", "export", "--file", config.toString());

        assertThat(exitCode).isNotZero();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportWithBothFormatsFails() throws IOException {
        Path config = writeConfig("version: 1\nrecipes:\n  - name: org.openrewrite.java.cleanup.RemoveUnusedImports\n");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute("config", "export", "--gradle", "--maven", "--file", config.toString());

        assertThat(exitCode).isNotZero();
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.33"})
    void fullGradleOutputsStandaloneBuildFile() throws IOException {
        Path config = writeConfig("version: 1\nrecipes:\n  - name: org.openrewrite.java.cleanup.RemoveUnusedImports\n");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute("config", "export", "--gradle", "--full", "--file", config.toString());

        assertThat(exitCode).as("stderr: %s", cli.stderr()).isZero();
        assertThat(cli.stdout()).contains("plugins {");
        assertThat(cli.stdout()).contains("repositories {");
        assertThat(cli.stdout()).contains("rewrite {");
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.34"})
    void fullMavenOutputsFullPomXml() throws IOException {
        Path config = writeConfig("version: 1\nrecipes:\n  - name: org.openrewrite.java.cleanup.RemoveUnusedImports\n");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute("config", "export", "--maven", "--full", "--file", config.toString());

        assertThat(exitCode).as("stderr: %s", cli.stderr()).isZero();
        assertThat(cli.stdout()).contains("<?xml");
        assertThat(cli.stdout()).contains("<groupId>io.github.atunkodev</groupId>");
    }

    private static final String WITH_OPTIONS = "version: 1\nrecipes:\n"
            + "  - name: org.openrewrite.java.ChangeMethodName\n    options:\n      newMethodName: bar\n";

    @Test
    @SVCs({"atunko:SVC_CORE_0009.1"})
    void exportWritesRewriteYmlToTheGivenPath() throws IOException {
        Path config = writeConfig(WITH_OPTIONS);
        Path yml = tempDir.resolve("rewrite.yml");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute(
                "config", "export", "--maven", "--file", config.toString(), "--rewrite-yml", yml.toString());

        assertThat(exitCode).as("stderr: %s", cli.stderr()).isZero();
        assertThat(cli.stdout()).doesNotContain("recipeList").endsWith("</plugin>\n");
        assertThat(Files.readString(yml)).contains("recipeList:", "newMethodName: \"bar\"");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.1"})
    void exportDoesNotOverwriteAnExistingRewriteYml() throws IOException {
        Path config = writeConfig(WITH_OPTIONS);
        Path yml = Files.writeString(tempDir.resolve("rewrite.yml"), "mine");
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute(
                "config", "export", "--gradle", "--file", config.toString(), "--rewrite-yml", yml.toString());

        assertThat(exitCode).isNotZero();
        assertThat(cli.stderr()).contains("already exists");
        assertThat(Files.readString(yml)).isEqualTo("mine");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportReachesStdoutThroughABufferedWriter() throws IOException {
        Path config = writeConfig(WITH_OPTIONS);
        CommandLineFixture cli = CommandLineFixture.create();
        StringWriter stdout = new StringWriter();
        cli.cmd().setOut(new PrintWriter(new BufferedWriter(stdout)));

        int exitCode = cli.execute("config", "export", "--gradle", "--file", config.toString());

        assertThat(exitCode).as("stderr: %s", cli.stderr()).isZero();
        assertThat(stdout.toString()).contains("rewrite {");
    }
}
