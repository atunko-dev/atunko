package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.Tree;
import org.openrewrite.marker.BuildTool;
import org.openrewrite.marker.Marker;

class ScanCacheTest {

    @TempDir
    Path temp;

    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final AtomicInteger scans = new AtomicInteger();
    private Path root;
    private Path jar;
    private String warning;
    private Path buildFile;
    private Change duringScan = () -> {};

    @BeforeEach
    void project() throws IOException {
        root = Files.createDirectories(temp.resolve("project")).toRealPath();
        Files.writeString(root.resolve("build.gradle"), "plugins { id 'java' }");
        Files.createDirectories(root.resolve("src/main/java"));
        // Older than any scan, however coarse the file system's clock is.
        for (String dir : List.of("src/main/java", "src/main", "src")) {
            Files.setLastModifiedTime(
                    root.resolve(dir), FileTime.from(Instant.now().minusSeconds(60)));
        }
        jar = Files.writeString(temp.resolve("library.jar"), "jar");
        buildFile = root.resolve("build.gradle");
    }

    private ProjectInfo scanner(Path dir) {
        scans.incrementAndGet();
        try {
            duringScan.apply();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<Marker> markers = List.of(new BuildTool(Tree.randomId(), BuildTool.Type.Gradle, "9.9.4"));
        SourceSet main = new SourceSet(
                SourceSet.MAIN, List.of(root.resolve("src/main/java")), List.of(), List.of(), List.of(jar));
        return new ProjectInfo(
                List.of(new ProjectModule(root, List.of(main), markers)),
                List.of(buildFile),
                Map.of(buildFile, markers),
                markers,
                ScanInputs.of(List.of(root.resolve("build.gradle"))),
                false,
                warning,
                root);
    }

    private ProjectInfo scan(Duration later) {
        ScanCache cache = new ScanCache(
                temp.resolve("cache"), temp.resolve("home"), Clock.fixed(now.plus(later), ZoneOffset.UTC));
        return cache.cached(root, this::scanner);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029"})
    void givenUnchangedProjectTheSavedScanIsUsed() {
        ProjectInfo first = scan(Duration.ZERO);

        ProjectInfo second = scan(Duration.ofHours(1));

        assertThat(scans).hasValue(1);
        assertThat(second).isEqualTo(first);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.1"})
    void givenChangedInputsTheProjectIsScannedAgain() throws IOException {
        scan(Duration.ZERO);
        List<Change> changes = List.of(
                () -> Files.writeString(root.resolve("build.gradle"), "plugins { id 'java-library' }"),
                () -> Files.writeString(root.resolve("gradle.properties"), "a=b"),
                () -> Files.writeString(
                        Files.createDirectories(root.resolve("libs")).resolve("local.jar"), "local"),
                () -> Files.createDirectories(root.resolve("src/integrationTest/java")),
                () -> Files.writeString(jar, "rebuilt jar"),
                () -> {
                    Files.createDirectories(temp.resolve("home/.m2"));
                    Files.writeString(temp.resolve("home/.m2/settings.xml"), "<settings/>");
                });
        for (Change change : changes) {
            change.apply();
            scan(Duration.ZERO);
        }

        assertThat(scans.get()).isEqualTo(changes.size() + 1);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.1"})
    void givenANewKotlinDirectoryTheProjectIsScannedAgain() throws IOException {
        scan(Duration.ZERO);

        Files.createDirectories(root.resolve("src/main/kotlin"));
        scan(Duration.ZERO);

        assertThat(scans).hasValue(2);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.1"})
    void givenOldScanTheProjectIsScannedAgain() {
        scan(Duration.ZERO);

        scan(ScanCache.MAX_AGE);

        assertThat(scans).hasValue(2);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.2"})
    void givenWarningOrUnreadableEntryTheProjectIsScannedAgain() throws IOException {
        warning = "no build models";
        scan(Duration.ZERO);
        scan(Duration.ZERO);
        assertThat(scans).hasValue(2);

        warning = null;
        scan(Duration.ZERO);
        try (var entries = Files.list(temp.resolve("cache"))) {
            Files.writeString(entries.findFirst().orElseThrow(), "broken");
        }
        assertThat(scan(Duration.ZERO).modules()).hasSize(1);
        assertThat(scans).hasValue(4);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.1"})
    void givenChangedBuildFileOutsideTheProjectItIsScannedAgain() throws IOException {
        Path outside = Files.writeString(temp.resolve("build.gradle"), "plugins {}");
        buildFile = outside;
        scan(Duration.ZERO);

        Files.writeString(outside, "plugins { id 'java' }");
        scan(Duration.ZERO);

        assertThat(scans).hasValue(2);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.2"})
    void givenSourceDirectoryCreatedWhileScanningTheScanIsNotSaved() {
        duringScan = () -> {
            // Later than the file system's clock can have been when the scan started.
            Path added = Files.createDirectories(root.resolve("src/added/java"));
            Files.setLastModifiedTime(
                    added.getParent(), FileTime.from(Instant.now().plusSeconds(60)));
        };
        scan(Duration.ZERO);
        duringScan = () -> {};
        scan(Duration.ZERO);

        assertThat(scans).hasValue(2);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0029.2"})
    void givenSourceDirectoryWithACoarserTimeThanTheScanStartTheScanIsNotSaved() {
        duringScan = () -> {
            Path added = Files.createDirectories(root.resolve("src/added/java"));
            Files.setLastModifiedTime(
                    added.getParent(), FileTime.from(Instant.now().minusSeconds(1)));
        };
        scan(Duration.ZERO);
        duringScan = () -> {};
        scan(Duration.ZERO);

        assertThat(scans).hasValue(2);
    }

    private interface Change {
        void apply() throws IOException;
    }
}
