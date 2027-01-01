package io.github.atunkodev.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.testing.CommandLineFixture;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunCommandOptionsTest {

    private static final String SOURCE = "package com.old;\n\npublic class Example {}\n";
    private static final String RECIPE = "org.openrewrite.java.ChangePackage";

    @TempDir
    Path project;

    @TempDir
    Path configDir;

    private Path source() throws IOException {
        return Files.writeString(project.resolve("Example.java"), SOURCE);
    }

    private Path config(String yaml) throws IOException {
        return Files.writeString(configDir.resolve("run.yml"), yaml);
    }

    private CommandLineFixture run(int expectedExitCode, String... args) {
        CommandLineFixture cli = CommandLineFixture.create();
        String[] all = new String[args.length + 4];
        all[0] = "run";
        all[1] = "--project-dir";
        all[2] = project.toString();
        all[3] = "--no-daemon";
        System.arraycopy(args, 0, all, 4, args.length);
        int exitCode = cli.execute(all);
        assertThat(exitCode)
                .as("stderr: %s, stdout: %s", cli.stderr(), cli.stdout())
                .isEqualTo(expectedExitCode);
        return cli;
    }

    private static String renamed() {
        return SOURCE.replace("com.old", "com.fresh");
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0012"})
    void optionValuesReachTheRecipe() throws IOException {
        Path file = source();

        run(0, "-r", RECIPE, "--option", "oldPackageName=com.old", "--option", "newPackageName=com.fresh");

        assertThat(file).content().isEqualTo(renamed());
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0012"})
    void unknownOptionChangesNothing() throws IOException {
        Path file = source();

        CommandLineFixture cli = run(1, "-r", RECIPE, "--option", "nope=1");

        assertThat(cli.stderr()).contains("unknown option nope");
        assertThat(file).content().isEqualTo(SOURCE);
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0012"})
    void unknownOptionFailsWithoutSourcesToo() {
        CommandLineFixture cli = run(1, "-r", RECIPE, "--option", "nope=1");

        assertThat(cli.stderr()).contains("unknown option nope");
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0011"})
    void dryRunPrintsTheDiffAndWritesNothing() throws IOException {
        Path file = source();

        CommandLineFixture cli = run(
                0,
                "-r",
                RECIPE,
                "--option",
                "oldPackageName=com.old",
                "--option",
                "newPackageName=com.fresh",
                "--dry-run");

        assertThat(cli.stdout())
                .contains("-package com.old;", "+package com.fresh;", "1 file(s) would change. Nothing was written.");
        assertThat(file).content().isEqualTo(SOURCE);
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0011"})
    void workspaceDryRunWritesNothing() throws IOException {
        Path module = Files.createDirectories(project.resolve("app/src/main/java"));
        Files.writeString(project.resolve("app/pom.xml"), """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>g</groupId>
              <artifactId>app</artifactId>
              <version>1</version>
            </project>
            """);
        Path file = Files.writeString(module.resolve("Example.java"), SOURCE);
        CommandLineFixture cli = CommandLineFixture.create();

        int exitCode = cli.execute(
                "run",
                "--workspace",
                project.toString(),
                "-r",
                RECIPE,
                "--option",
                "oldPackageName=com.old",
                "--option",
                "newPackageName=com.fresh",
                "--dry-run");

        assertThat(exitCode).as(cli.stderr()).isZero();
        assertThat(cli.stdout()).contains("+package com.fresh;", "Dry run: nothing was written.");
        assertThat(file).content().isEqualTo(SOURCE);
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0010"})
    void configRunsRecipesWithTheirOptions() throws IOException {
        source();
        Path config = config("""
            version: 1
            recipes:
              - name: org.openrewrite.java.ChangePackage
                options:
                  oldPackageName: com.old
                  newPackageName: com.fresh
            """);

        run(0, "--config", config.toString());

        assertThat(project.resolve("Example.java")).content().isEqualTo(renamed());
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.2"})
    void configExclusionsAreNotRun() throws IOException {
        Path file = Files.writeString(
                project.resolve("Example.java"),
                "package com.old;\n\nimport java.util.Map;\n\npublic class Example {}\n");
        Path recipes = Files.writeString(configDir.resolve("rewrite.yml"), """
            type: specs.openrewrite.org/v1beta/recipe
            name: test.Both
            displayName: Both
            description: Both.
            recipeList:
              - org.openrewrite.java.RemoveUnusedImports
              - org.openrewrite.java.ChangePackage:
                  oldPackageName: com.old
                  newPackageName: com.fresh
            """);
        Path config = config("""
            version: 1
            recipes:
              - name: test.Both
                exclude: [org.openrewrite.java.RemoveUnusedImports]
            """);

        run(0, "--config", config.toString(), "--recipes-file", recipes.toString());

        assertThat(file).content().contains("package com.fresh;", "import java.util.Map;");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.3"})
    void configThatExcludesAnUnknownSubRecipeChangesNothing() throws IOException {
        Path file = source();
        Path config = config("""
            version: 1
            recipes:
              - name: org.openrewrite.java.RemoveUnusedImports
                exclude: [some.Recipe]
            """);

        CommandLineFixture cli = run(1, "--config", config.toString());

        assertThat(cli.stderr()).contains("cannot exclude 'some.Recipe'");
        assertThat(file).content().isEqualTo(SOURCE);
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0010"})
    void unreadableOrEmptyConfigIsAnError() throws IOException {
        assertThat(run(1, "--config", configDir.resolve("missing.yml").toString())
                        .stderr())
                .contains("cannot read run configuration");
        assertThat(run(2, "--config", config("version: 1\nrecipes: []\n").toString())
                        .stderr())
                .contains("no recipes");
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0010"})
    void recipeAndConfigExcludeEachOther() throws IOException {
        assertThat(run(2, "-r", RECIPE, "--config", "x.yml").stderr()).contains("exactly one of");
    }
}
