package io.github.atunkodev.distribution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Starts the Web UI from the shadow JAR, as a user without a checkout does. */
class ShadowJarWebUiTest {

    private static final Duration START_LIMIT = Duration.ofMinutes(2);

    @TempDir
    private Path temp;

    @Test
    @SVCs({"atunko:SVC_CLI_0006.3"})
    void servesTheBuiltFrontend() throws Exception {
        Path home = Files.createDirectory(temp.resolve("home"));
        Path project = Files.createDirectory(temp.resolve("project"));
        Files.writeString(project.resolve("settings.gradle"), "");
        Path log = temp.resolve("web.log");
        int port = freePort();

        Process process = new ProcessBuilder(
                        ProcessHandle.current().info().command().orElseThrow(),
                        "-Duser.home=" + home,
                        "-jar",
                        System.getProperty("atunko.shadow-jar"),
                        "webui",
                        "--port=" + port)
                .directory(project.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        try {
            HttpResponse<String> page = firstResponse(process, port);

            assertThat(page.statusCode())
                    .as(() -> "Output of the Web UI:\n" + read(log))
                    .isEqualTo(200);
            assertThat(page.body()).contains("VAADIN/build/");
            assertThat(filesIn(project)).containsExactly("settings.gradle");
            assertThat(filesIn(home)).noneMatch(file -> file.contains("vaadin"));
        } finally {
            process.destroy();
            process.waitFor();
        }
    }

    private static HttpResponse<String> firstResponse(Process process, int port) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/"))
                .timeout(START_LIMIT)
                .build();
        Instant deadline = Instant.now().plus(START_LIMIT);
        try (HttpClient client =
                HttpClient.newBuilder().followRedirects(Redirect.NORMAL).build()) {
            while (true) {
                try {
                    return client.send(request, BodyHandlers.ofString());
                } catch (ConnectException e) {
                    if (!process.isAlive() || Instant.now().isAfter(deadline)) {
                        throw e;
                    }
                    Thread.sleep(200);
                }
            }
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static List<String> filesIn(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> directory.relativize(file).toString())
                    .toList();
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            return e.toString();
        }
    }
}
