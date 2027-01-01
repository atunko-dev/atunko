package io.github.atunkodev.daemon;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.atunkodev.daemon.protocol.DaemonMessage;
import io.github.atunkodev.daemon.protocol.ProtocolCodec;
import io.github.reqstool.annotations.SVCs;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class DaemonServerTest {

    private static final String RECIPE = "org.openrewrite.java.RemoveUnusedImports";
    private static final String VERSION = "0.1.0-TEST";

    @TempDir
    Path registryDir;

    @TempDir
    Path projectRoot;

    private DaemonServer server;
    private DaemonRegistry registry;
    private Thread serverThread;

    @BeforeEach
    void setUp() throws Exception {
        Files.createDirectories(projectRoot.resolve("src"));
        Files.writeString(projectRoot.resolve("src/A.java"), """
            import java.util.List;
            class A {}
            """);
        registry = new DaemonRegistry(registryDir, entry -> {});
    }

    private void start(Duration idleTimeout) throws Exception {
        server = new DaemonServer(projectRoot, VERSION, idleTimeout, new RecipeExecutionEngine(), registry);
        server.register();
        serverThread = new Thread(server::serve, "daemon-test");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        if (server != null) {
            server.close();
        }
        // close() only signals: it sets running=false and closes the socket, then returns while the serve loop may
        // still be inside handle() -> registry.touch(). JUnit deletes @TempDir as soon as this method returns, and
        // DaemonRegistry.write starts with createDirectories, so the two race — either the write fails, or it
        // re-creates the directory mid-deletion and JUnit fails instead. Join before releasing the fixture.
        joinServerThread(serverThread);
    }

    /** Shared with the other tests that run a server on a thread of their own. */
    static void joinServerThread(Thread serverThread) throws InterruptedException {
        if (serverThread == null) {
            return;
        }
        serverThread.join(Duration.ofSeconds(30).toMillis());
        if (serverThread.isAlive()) {
            throw new IllegalStateException(
                    "daemon server thread did not stop; it would outlive @TempDir and race its deletion");
        }
    }

    /** One request/response exchange, with the handshake. */
    private DaemonMessage exchange(String token, DaemonMessage request) throws Exception {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.port())) {
            Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
            BufferedReader in =
                    new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

            ProtocolCodec.write(out, new DaemonMessage.Hello(token, VERSION));
            DaemonMessage handshake = ProtocolCodec.read(in);
            if (handshake instanceof DaemonMessage.Failure) {
                return handshake;
            }
            ProtocolCodec.write(out, request);
            return ProtocolCodec.read(in);
        }
    }

    /** Polls rather than sleeps a fixed time; no new test dependency is worth one await helper. */
    private static void awaitTrue(BooleanSupplier condition, String what) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting: " + what);
    }

    private DaemonMessage.Execute executeRecipe() {
        return new DaemonMessage.Execute(List.of(new RecipeEntry(RECIPE)), false);
    }

    @Test
    @Timeout(120)
    @SVCs({"atunko:SVC_CORE_0023"})
    void reusesParsedSourcesAcrossRequests() throws Exception {
        start(Duration.ofMinutes(5));

        DaemonMessage first = exchange(server.token(), executeRecipe());
        DaemonMessage second = exchange(server.token(), executeRecipe());

        assertThat(first).isInstanceOf(DaemonMessage.ExecuteResult.class);
        assertThat(((DaemonMessage.ExecuteResult) first).parsedFromCache())
                .as("first request must parse")
                .isFalse();
        assertThat(((DaemonMessage.ExecuteResult) second).parsedFromCache())
                .as("second request against an unchanged project must not re-parse")
                .isTrue();
    }

    @Test
    @Timeout(120)
    void reparsesAfterASourceFileChanges() throws Exception {
        start(Duration.ofMinutes(5));
        exchange(server.token(), executeRecipe());

        Files.writeString(projectRoot.resolve("src/A.java"), """
                                    import java.util.concurrent.atomic.AtomicInteger;
                        class A { int x; }
            """);

        DaemonMessage after = exchange(server.token(), executeRecipe());

        assertThat(((DaemonMessage.ExecuteResult) after).parsedFromCache()).isFalse();
    }

    @Test
    @Timeout(60)
    @SVCs({"atunko:SVC_CORE_0023.3"})
    void refusesRequestWithWrongToken() throws Exception {
        start(Duration.ofMinutes(5));

        DaemonMessage response = exchange("not-the-token", executeRecipe());

        assertThat(response).isInstanceOf(DaemonMessage.Failure.class);
        assertThat(((DaemonMessage.Failure) response).message()).isEqualTo("unauthorized");
    }

    @Test
    @Timeout(60)
    void statusReportsProjectRootAndPid() throws Exception {
        start(Duration.ofMinutes(5));

        DaemonMessage response = exchange(server.token(), new DaemonMessage.Status());

        assertThat(response).isInstanceOf(DaemonMessage.StatusResult.class);
        DaemonMessage.StatusResult status = (DaemonMessage.StatusResult) response;
        assertThat(Path.of(status.projectRoot()))
                .isEqualTo(projectRoot.toAbsolutePath().normalize());
        assertThat(status.pid()).isEqualTo(ProcessHandle.current().pid());
        assertThat(status.atunkoVersion()).isEqualTo(VERSION);
    }

    @Test
    @Timeout(60)
    void stopRequestShutsTheDaemonDownAndDeregisters() throws Exception {
        start(Duration.ofMinutes(5));
        assertThat(registry.find(projectRoot)).isPresent();

        assertThat(exchange(server.token(), new DaemonMessage.Stop())).isInstanceOf(DaemonMessage.Ok.class);

        awaitTrue(() -> !serverThread.isAlive(), "daemon thread exits after a stop request");
        assertThat(registry.find(projectRoot)).isEmpty();
    }

    @Test
    @Timeout(60)
    @SVCs({"atunko:SVC_CORE_0023.7"})
    void finishesRegistryUpdatesBeforeReplying() throws Exception {
        SlowRegistry slow = new SlowRegistry(registryDir);
        registry = slow;
        start(Duration.ofMinutes(5));

        exchange(server.token(), new DaemonMessage.Status());
        assertThat(slow.completedUpdates).as("touched before the reply").hasValue(1);

        exchange(server.token(), new DaemonMessage.Stop());
        assertThat(slow.completedUpdates).as("deregistered before the reply").hasValue(2);
        assertThat(registry.find(projectRoot)).isEmpty();

        joinServerThread(serverThread);
        assertThat(slow.completedUpdates)
                .as("no registry update after acknowledging the stop")
                .hasValue(2);
    }

    /** Slow updates, so a reply sent before them would reach the client while they are still running. */
    private static final class SlowRegistry extends DaemonRegistry {

        final AtomicInteger completedUpdates = new AtomicInteger();

        SlowRegistry(Path dir) {
            super(dir, entry -> {});
        }

        @Override
        public void touch(Path projectRoot) {
            pause();
            super.touch(projectRoot);
            completedUpdates.incrementAndGet();
        }

        @Override
        public void remove(Path projectRoot) {
            pause();
            super.remove(projectRoot);
            completedUpdates.incrementAndGet();
        }

        private static void pause() {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test
    @Timeout(60)
    @SVCs({"atunko:SVC_CORE_0023.2"})
    void exitsAfterIdleTimeout() throws Exception {
        start(Duration.ofMillis(500));

        awaitTrue(() -> !serverThread.isAlive(), "idle daemon exits on its own");
        assertThat(registry.find(projectRoot)).isEmpty();
    }

    @Test
    @Timeout(60)
    void registersItselfWithPortAndToken() throws Exception {
        start(Duration.ofMinutes(5));

        DaemonEntry entry = registry.find(projectRoot).orElseThrow();

        assertThat(entry.port()).isEqualTo(server.port());
        assertThat(entry.token()).isEqualTo(server.token());
        assertThat(entry.atunkoVersion()).isEqualTo(VERSION);
        assertThat(entry.isProcessAlive()).isTrue();
    }

    @Test
    void configuredIdleTimeoutAcceptsBothSecondsAndIso8601() {
        System.setProperty(DaemonServer.IDLE_TIMEOUT_PROPERTY, "90");
        try {
            assertThat(DaemonServer.configuredIdleTimeout()).isEqualTo(Duration.ofSeconds(90));
            System.setProperty(DaemonServer.IDLE_TIMEOUT_PROPERTY, "PT5M");
            assertThat(DaemonServer.configuredIdleTimeout()).isEqualTo(Duration.ofMinutes(5));
            System.setProperty(DaemonServer.IDLE_TIMEOUT_PROPERTY, "nonsense");
            assertThat(DaemonServer.configuredIdleTimeout()).isEqualTo(DaemonServer.DEFAULT_IDLE_TIMEOUT);
        } finally {
            System.clearProperty(DaemonServer.IDLE_TIMEOUT_PROPERTY);
        }
    }

    @Test
    @Timeout(60)
    void listensOnLoopbackOnly() throws Exception {
        start(Duration.ofMinutes(5));

        DaemonEntry entry = registry.find(projectRoot).orElseThrow();
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), entry.port())) {
            assertThat(socket.isConnected()).isTrue();
            assertThat(socket.getInetAddress().isLoopbackAddress()).isTrue();
        }
    }

    @Test
    @Timeout(120)
    @SVCs({"atunko:SVC_CORE_0023.8"})
    void appliesRecipesInOrderWithTheirOptions() throws Exception {
        Files.writeString(projectRoot.resolve("src/A.java"), """
            import java.util.ArrayList;
            import java.util.Map;
            class A { ArrayList<String> l; }
            """);
        start(Duration.ofMinutes(5));

        DaemonMessage reply = exchange(
                server.token(),
                new DaemonMessage.Execute(
                        List.of(
                                new RecipeEntry(RECIPE),
                                new RecipeEntry(
                                        "org.openrewrite.java.ChangeType",
                                        Map.of(
                                                "oldFullyQualifiedTypeName", "java.util.ArrayList",
                                                "newFullyQualifiedTypeName", "java.util.LinkedList",
                                                "ignoreDefinition", true),
                                        null),
                                new RecipeEntry(
                                        "org.openrewrite.RenameFile",
                                        Map.of("fileMatcher", "**/A.java", "fileName", "B.java"),
                                        null)),
                        false));

        assertThat(reply)
                .isInstanceOfSatisfying(
                        DaemonMessage.ExecuteResult.class,
                        result -> assertThat(result.changedFiles())
                                .singleElement()
                                .satisfies(file -> {
                                    assertThat(file.toFileChange().path()).isEqualTo(Path.of("src/B.java"));
                                    assertThat(file.toFileChange().previousPath())
                                            .isEqualTo(Path.of("src/A.java"));
                                    assertThat(file.after())
                                            .contains("LinkedList<String>")
                                            .doesNotContain("java.util.Map");
                                    assertThat(file.recipeNames()).hasSize(3);
                                }));
    }

    @Test
    @Timeout(120)
    @SVCs({"atunko:SVC_CORE_0023.8"})
    void reportsAMisconfiguredRecipeAsARecipeFailure() throws Exception {
        start(Duration.ofMinutes(5));

        DaemonMessage reply = exchange(
                server.token(),
                new DaemonMessage.Execute(List.of(new RecipeEntry("org.openrewrite.java.ChangeType")), false));

        assertThat(reply)
                .isInstanceOfSatisfying(
                        DaemonMessage.RecipeFailed.class,
                        failed -> assertThat(failed.message())
                                .contains("org.openrewrite.java.ChangeType", "oldFullyQualifiedTypeName"));
    }

    @Test
    @Timeout(180)
    @SVCs({"atunko:SVC_CORE_0023.9"})
    void parsesBuildFilesAndResourcesAndPassesOnWarnings() throws Exception {
        Files.writeString(projectRoot.resolve("pom.xml"), """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <parent>
                <groupId>com.example.missing</groupId>
                <artifactId>parent</artifactId>
                <version>1.0</version>
              </parent>
              <artifactId>sample</artifactId>
            </project>
            """);
        Files.writeString(projectRoot.resolve("app.properties"), "old.key=1\n");
        start(Duration.ofMinutes(5));
        var rename = new RecipeEntry(
                "org.openrewrite.properties.ChangePropertyKey",
                Map.of("oldPropertyKey", "old.key", "newPropertyKey", "new.key"),
                null);
        var request = new DaemonMessage.Execute(List.of(rename), false);

        var broken = (DaemonMessage.ExecuteResult) exchange(server.token(), request);
        assertThat(broken.changedFiles())
                .extracting(DaemonMessage.ChangedFile::path)
                .containsExactly("app.properties");
        assertThat(broken.warnings()).singleElement().asString().contains("com.example.missing");

        // Repairing the build must be noticed without restarting the daemon.
        Files.writeString(projectRoot.resolve("pom.xml"), """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>com.example</groupId>
              <artifactId>sample</artifactId>
              <version>1.0</version>
            </project>
            """);
        var repaired = (DaemonMessage.ExecuteResult) exchange(server.token(), request);
        assertThat(repaired.warnings()).isEmpty();
    }

    @Test
    @Timeout(120)
    @SVCs({"atunko:SVC_CORE_0020.4"})
    void runsConfigDirRecipesAndPicksUpChanges(@TempDir Path configDir) throws Exception {
        Path file = configDir.resolve("recipes/mine.yml");
        Files.createDirectories(file.getParent());
        String recipe = """
            type: specs.openrewrite.org/v1beta/recipe
            name: %s
            displayName: Mine
            description: Mine.
            recipeList:
              - org.openrewrite.java.RemoveUnusedImports
            """;
        Files.writeString(file, recipe.formatted("com.example.Aa"));
        String previous = System.getProperty("atunko.config.dir");
        System.setProperty("atunko.config.dir", configDir.toString());
        try {
            server = new DaemonServer(projectRoot, VERSION, Duration.ofMinutes(5), DaemonMain::engine, registry);
            server.register();
            serverThread = new Thread(server::serve, "daemon-test");
            serverThread.setDaemon(true);
            serverThread.start();

            DaemonMessage first = exchange(
                    server.token(), new DaemonMessage.Execute(List.of(new RecipeEntry("com.example.Aa")), false));
            Files.writeString(file, recipe.formatted("com.example.BB"));
            DaemonMessage second = exchange(
                    server.token(), new DaemonMessage.Execute(List.of(new RecipeEntry("com.example.BB")), false));

            assertThat(first).isInstanceOf(DaemonMessage.ExecuteResult.class);
            assertThat(second).isInstanceOf(DaemonMessage.ExecuteResult.class);
            assertThat(((DaemonMessage.ExecuteResult) second).parsedFromCache()).isTrue();
        } finally {
            if (previous == null) {
                System.clearProperty("atunko.config.dir");
            } else {
                System.setProperty("atunko.config.dir", previous);
            }
        }
    }

    @Test
    @Timeout(120)
    @SVCs({"atunko:SVC_CORE_0027.3"})
    void refusesARunWhenRecipeAndModuleFilesBothChanged(@TempDir Path configDir) throws Exception {
        Path recipes = configDir.resolve("recipes/mine.yml");
        Files.createDirectories(recipes.getParent());
        String previous = System.getProperty("atunko.config.dir");
        System.setProperty("atunko.config.dir", configDir.toString());
        try {
            server = new DaemonServer(projectRoot, VERSION, Duration.ofMinutes(5), DaemonMain::engine, registry);
            server.register();
            serverThread = new Thread(server::serve, "daemon-test");
            serverThread.setDaemon(true);
            serverThread.start();
            assertThat(exchange(server.token(), executeRecipe())).isInstanceOf(DaemonMessage.ExecuteResult.class);

            Files.writeString(recipes, """
                type: specs.openrewrite.org/v1beta/recipe
                name: com.example.Mine
                displayName: Mine
                description: Mine.
                recipeList:
                  - org.openrewrite.java.RemoveUnusedImports
                """);
            Files.writeString(configDir.resolve("recipe-modules.yml"), "modules: []\n");

            DaemonMessage reply = exchange(server.token(), executeRecipe());

            assertThat(reply).isInstanceOf(DaemonMessage.Failure.class);
            assertThat(((DaemonMessage.Failure) reply).message()).contains("module configuration changed");
        } finally {
            if (previous == null) {
                System.clearProperty("atunko.config.dir");
            } else {
                System.setProperty("atunko.config.dir", previous);
            }
        }
    }
}
