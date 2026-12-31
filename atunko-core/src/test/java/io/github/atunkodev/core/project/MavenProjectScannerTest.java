package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MavenProjectScannerTest {

    private final MavenProjectScanner scanner = new MavenProjectScanner();

    private static final Path MAVEN_PROJECT_DIR = Path.of("src/test/resources/fixtures/maven-project");

    @Test
    @SVCs({"atunko:SVC_CORE_MAVEN_0001"})
    void scanReturnsNonEmptyClasspath() {
        ProjectInfo info = scanner.scan(MAVEN_PROJECT_DIR);

        assertThat(info.classpath()).isNotEmpty();
        assertThat(info.classpath()).anyMatch(path -> path.toString().endsWith(".jar"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_MAVEN_0001"})
    void scanReturnsSourceDirectories() {
        ProjectInfo info = scanner.scan(MAVEN_PROJECT_DIR);

        assertThat(info.sourceDirs()).isNotEmpty();
        assertThat(info.sourceDirs()).anyMatch(path -> path.toString().contains("src/main/java"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0016.1"})
    void scanReportsThePomsOfTheBuildAsBuildFiles() {
        // Poms live above the source directories, so they have to be reported separately for the parser to see them.
        ProjectInfo info = scanner.scan(MAVEN_PROJECT_DIR);

        assertThat(info.buildFiles()).isNotEmpty();
        assertThat(info.buildFiles())
                .allMatch(path -> path.getFileName().toString().equals("pom.xml"));
        assertThat(info.buildFiles()).anyMatch(path -> path.endsWith("maven-project/pom.xml"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_MAVEN_0001"})
    void scanNonExistentDirectoryThrows() {
        assertThatThrownBy(() -> scanner.scan(Path.of("/nonexistent/maven/project")))
                .isInstanceOf(Exception.class);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.2"})
    void scanWarnsAboutAJarThatCannotBeDownloaded(@TempDir Path temp) throws IOException {
        // A repository that has the pom of a dependency but not its jar.
        HttpServer repository = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        byte[] dependency = pom("nojar", "").getBytes(StandardCharsets.UTF_8);
        repository.createContext("/", exchange -> {
            boolean found = exchange.getRequestURI().getPath().endsWith(".pom");
            exchange.sendResponseHeaders(found ? 200 : 404, found ? dependency.length : -1);
            if (found) {
                exchange.getResponseBody().write(dependency);
            }
            exchange.close();
        });
        repository.start();
        String url = "http://localhost:" + repository.getAddress().getPort();
        Files.writeString(temp.resolve("pom.xml"), pom("app", """
            <repositories>
              <repository><id>test</id><url>%s</url></repository>
            </repositories>
            <dependencies>
              <dependency><groupId>test</groupId><artifactId>nojar</artifactId><version>1.0</version></dependency>
            </dependencies>
            """.formatted(url)));
        try {
            ProjectInfo info = scanner.scan(temp);

            assertThat(info.warning()).contains("cannot be downloaded");
        } finally {
            repository.stop(0);
        }
    }

    private static String pom(String artifactId, String rest) {
        return """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <modelVersion>4.0.0</modelVersion>
              <groupId>test</groupId>
              <artifactId>%s</artifactId>
              <version>1.0</version>
              %s
            </project>
            """.formatted(artifactId, rest);
    }
}
