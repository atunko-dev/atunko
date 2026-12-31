package io.github.atunkodev.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.daemon.DaemonClient;
import io.github.atunkodev.daemon.DaemonDirs;
import io.github.atunkodev.daemon.DaemonRegistry;
import io.github.atunkodev.testing.CommandLineFixture;
import io.github.atunkodev.testing.DaemonProcesses;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end behaviour of {@code atunko run} with the daemon in play, including the case that matters most: the
 * daemon must not change the answer.
 */
class RunCommandDaemonTest {

    private static final String RECIPE = "org.openrewrite.java.RemoveUnusedImports";

    @TempDir
    Path registryDir;

    @TempDir
    Path projectDir;

    @BeforeEach
    void setUp() throws Exception {
        System.setProperty(DaemonDirs.REGISTRY_DIR_PROPERTY, registryDir.toString());
        // Long enough that a daemon cannot idle out mid-test — the first run builds the recipe environment and
        // takes minutes on CI. Teardown kills whatever is still running, so nothing outlives the suite.
        System.setProperty("atunko.daemon.idle-timeout", "600");
        Files.writeString(projectDir.resolve("Sample.java"), """
            import java.util.List;
            import java.util.Map;

            class Sample {
                Map<String, String> field;
            }
            """);
    }

    @AfterEach
    void tearDown() {
        DaemonProcesses.stopAll(registryDir);
        System.clearProperty(DaemonDirs.REGISTRY_DIR_PROPERTY);
        System.clearProperty("atunko.daemon.idle-timeout");
        System.clearProperty(DaemonClient.DISABLED_PROPERTY);
    }

    private String sourceNow() throws Exception {
        return Files.readString(projectDir.resolve("Sample.java"));
    }

    @Test
    @Timeout(600)
    @SVCs({"atunko:SVC_CLI_0009"})
    void daemonRunMatchesInProcessRun() throws Exception {
        String original = sourceNow();

        CommandLineFixture inProcess = CommandLineFixture.create();
        int inProcessExit =
                inProcess.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString(), "--no-daemon");
        String afterInProcess = sourceNow();

        // Reset and repeat through the daemon.
        Files.writeString(projectDir.resolve("Sample.java"), original);

        CommandLineFixture viaDaemon = CommandLineFixture.create();
        int daemonExit = viaDaemon.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString());
        String afterDaemon = sourceNow();

        assertThat(daemonExit).as("exit status must match").isEqualTo(inProcessExit);
        assertThat(afterDaemon)
                .as("the daemon must produce byte-identical output to in-process execution")
                .isEqualTo(afterInProcess);
        assertThat(viaDaemon.stdout()).isEqualTo(inProcess.stdout());
    }

    @Test
    @Timeout(300)
    @SVCs({"atunko:SVC_CLI_0009.1"})
    void fallsBackWhenDaemonUnreachable() throws Exception {
        // A registry entry pointing at a port nothing listens on: what a crashed daemon leaves behind.
        new DaemonRegistry(registryDir)
                .write(new io.github.atunkodev.daemon.DaemonEntry(
                        projectDir.toRealPath(),
                        unusedPort(),
                        ProcessHandle.current().pid(),
                        io.github.atunkodev.daemon.AtunkoVersion.current(),
                        "token",
                        System.currentTimeMillis()));

        CommandLineFixture fixture = CommandLineFixture.create();
        int exit = fixture.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString());

        assertThat(exit).as("a daemon problem must not fail the run").isZero();
        assertThat(fixture.stderr()).contains("Daemon unavailable").contains("running in this process");
        assertThat(sourceNow()).as("the recipe still applied").doesNotContain("import java.util.List;");
    }

    @Test
    @Timeout(300)
    @SVCs({"atunko:SVC_CLI_0009.2"})
    void noDaemonFlagStartsNoDaemon() {
        CommandLineFixture fixture = CommandLineFixture.create();

        int exit = fixture.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString(), "--no-daemon");

        assertThat(exit).isZero();
        assertThat(new DaemonRegistry(registryDir).list())
                .as("--no-daemon must neither start nor contact a daemon")
                .isEmpty();
        assertThat(fixture.stderr()).doesNotContain("Started an atunko daemon");
    }

    @Test
    @Timeout(300)
    @SVCs({"atunko:SVC_CLI_0009.2"})
    void disabledPropertyStartsNoDaemon() {
        System.setProperty(DaemonClient.DISABLED_PROPERTY, "true");

        CommandLineFixture fixture = CommandLineFixture.create();
        int exit = fixture.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString());

        assertThat(exit).isZero();
        assertThat(new DaemonRegistry(registryDir).list()).isEmpty();
    }

    @Test
    @Timeout(300)
    @SVCs({"atunko:SVC_CORE_0028.3"})
    void disabledCacheStartsNoDaemon() {
        System.setProperty("atunko.lst.cache.disabled", "true");
        try {
            CommandLineFixture fixture = CommandLineFixture.create();
            int exit = fixture.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString());

            assertThat(exit).isZero();
            assertThat(new DaemonRegistry(registryDir).list()).isEmpty();
        } finally {
            System.clearProperty("atunko.lst.cache.disabled");
        }
    }

    @Test
    @Timeout(600)
    void announcesTheDaemonItStarted() {
        CommandLineFixture fixture = CommandLineFixture.create();

        fixture.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString());

        assertThat(fixture.stderr())
                .as("auto-start is only acceptable if the user is told about it")
                .contains("Started an atunko daemon")
                .contains("atunko daemon stop");
    }

    @Test
    @Timeout(300)
    void userRecipeSourcesBypassTheDaemon() throws Exception {
        Path recipesFile = projectDir.resolve("recipes.yml");
        Files.writeString(recipesFile, """
            type: specs.openrewrite.org/v1beta/recipe
            name: io.example.NoOp
            displayName: No-op
            description: Does nothing.
            recipeList: []
            """);

        CommandLineFixture fixture = CommandLineFixture.create();
        fixture.execute(
                "run",
                "-r",
                "io.example.NoOp",
                "--project-dir",
                projectDir.toString(),
                "--recipes-file",
                recipesFile.toString());

        assertThat(new DaemonRegistry(registryDir).list())
                .as("the daemon builds its environment from its own classpath and would not see this recipe")
                .isEmpty();
    }

    @Test
    @Timeout(600)
    @SVCs({"atunko:SVC_CLI_0011"})
    void dryRunThroughTheDaemonWritesNothing() throws Exception {
        String original = sourceNow();

        CommandLineFixture fixture = CommandLineFixture.create();
        int exit = fixture.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString(), "--dry-run");

        assertThat(exit).isZero();
        assertThat(fixture.stderr()).contains("Started an atunko daemon").doesNotContain("running in this process");
        assertThat(fixture.stdout()).contains("-import java.util.List;").contains("Nothing was written");
        assertThat(sourceNow()).isEqualTo(original);
    }

    private static int unusedPort() {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @Timeout(600)
    @SVCs({"atunko:SVC_CORE_0023.8"})
    void aMisconfiguredRecipeFailsTheSameWayWithAndWithoutTheDaemon() throws Exception {
        String original = sourceNow();
        String[] run = {"run", "-r", "org.openrewrite.java.ChangeType", "--project-dir", projectDir.toString()};

        CommandLineFixture viaDaemon = CommandLineFixture.create();
        int daemonExit = viaDaemon.execute(run);
        CommandLineFixture inProcess = CommandLineFixture.create();
        int inProcessExit = inProcess.execute(run[0], run[1], run[2], run[3], run[4], "--no-daemon");

        assertThat(daemonExit).isNotZero().isEqualTo(inProcessExit);
        assertThat(viaDaemon.stderr()).contains("oldFullyQualifiedTypeName").doesNotContain("running in this process");
        assertThat(inProcess.stderr()).contains("oldFullyQualifiedTypeName");
        assertThat(sourceNow()).isEqualTo(original);
    }

    @Test
    @Timeout(600)
    @SVCs({"atunko:SVC_CLI_0003.1", "atunko:SVC_CORE_0023.9"})
    void changesBuildFilesTheSameWayWithAndWithoutTheDaemon() throws Exception {
        Path pom = projectDir.resolve("pom.xml");
        String original = """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>com.example</groupId>
              <artifactId>sample</artifactId>
              <version>1.0</version>
              <dependencies>
                <dependency>
                  <groupId>commons-io</groupId>
                  <artifactId>commons-io</artifactId>
                  <version>2.11.0</version>
                </dependency>
                <dependency>
                  <groupId>commons-io</groupId>
                  <artifactId>commons-io</artifactId>
                  <version>2.11.0</version>
                </dependency>
              </dependencies>
            </project>
            """;
        String recipe = "org.openrewrite.maven.RemoveDuplicateDependencies";

        Files.writeString(pom, original);
        CommandLineFixture inProcess = CommandLineFixture.create();
        inProcess.execute("run", "-r", recipe, "--project-dir", projectDir.toString(), "--no-daemon");
        String afterInProcess = Files.readString(pom);

        Files.writeString(pom, original);
        CommandLineFixture viaDaemon = CommandLineFixture.create();
        viaDaemon.execute("run", "-r", recipe, "--project-dir", projectDir.toString());

        assertThat(inProcess.stdout()).contains("Changed: pom.xml");
        assertThat(afterInProcess).containsOnlyOnce("<artifactId>commons-io</artifactId>");
        assertThat(Files.readString(pom)).isEqualTo(afterInProcess);
        assertThat(viaDaemon.stdout()).isEqualTo(inProcess.stdout());
        assertThat(inProcess.stderr()).doesNotContain("Warning");
    }

    @Test
    @Timeout(600)
    @SVCs({"atunko:SVC_CLI_0003.1", "atunko:SVC_CORE_0023.9"})
    void unreadableBuildIsWarnedAboutWithAndWithoutTheDaemon() throws Exception {
        String original = sourceNow();
        Files.writeString(
                projectDir.resolve("pom.xml"),
                "<project><modelVersion>4.0.0</modelVersion><parent>"
                        + "<groupId>com.example.missing</groupId><artifactId>parent</artifactId><version>1</version>"
                        + "</parent><artifactId>sample</artifactId></project>");

        CommandLineFixture inProcess = CommandLineFixture.create();
        int inProcessExit =
                inProcess.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString(), "--no-daemon");
        assertThat(sourceNow()).doesNotContain("import java.util.List;");
        Files.writeString(projectDir.resolve("Sample.java"), original);
        CommandLineFixture viaDaemon = CommandLineFixture.create();
        int daemonExit = viaDaemon.execute("run", "-r", RECIPE, "--project-dir", projectDir.toString());

        assertThat(inProcessExit).isZero();
        assertThat(daemonExit).isZero();
        assertThat(inProcess.stderr())
                .contains("Warning: Cannot read the build")
                .contains("com.example.missing");
        assertThat(viaDaemon.stderr())
                .contains("Warning: Cannot read the build")
                .contains("com.example.missing");
        assertThat(sourceNow()).doesNotContain("import java.util.List;");
    }

    @Test
    @Timeout(600)
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void recipeWarningsArePrintedWithAndWithoutADaemon() throws Exception {
        String original = sourceNow();
        String recipe = "io.github.atunkodev.cli.testrecipes.WarnsInFiles";
        String warning = "Warning: " + recipe + ": Sample.java: repository unreachable";

        CommandLineFixture inProcess = CommandLineFixture.create();
        inProcess.execute("run", "-r", recipe, "--project-dir", projectDir.toString(), "--no-daemon");
        CommandLineFixture viaDaemon = CommandLineFixture.create();
        viaDaemon.execute("run", "-r", recipe, "--project-dir", projectDir.toString());

        assertThat(inProcess.stderr()).contains(warning);
        assertThat(viaDaemon.stderr()).contains(warning).doesNotContain("Daemon unavailable");
        assertThat(sourceNow()).isEqualTo(original);
    }
}
