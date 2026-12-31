package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.config.ConfigDirs;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.SourceFile;
import org.openrewrite.maven.tree.MavenResolutionResult;

class LstStoreTest {

    @TempDir
    Path project;

    @TempDir
    Path cache;

    private String previous;

    @BeforeEach
    void setUp() throws IOException {
        previous = System.setProperty(ConfigDirs.CACHE_DIR_PROPERTY, cache.toString());
        write("src/main/java/demo/A.java", "package demo;\n\npublic class A {\n    B b;\n}\n");
        write("src/main/java/demo/B.java", "package demo;\n\npublic class B {}\n");
        write("Cargo.toml", "[package]\nname = \"demo\"\n");
        write("notes.txt", "notes\n");
        write("data.bin", "\0\1\2");
        write("config.yml", "a: 1\n");
        write("broken.json", "{ not json");
        // Data of the project that happens to have the name of a build file, and resolves to nothing.
        write("src/test/resources/fixture/pom.xml", "<not-a-pom/>");
    }

    @AfterEach
    void tearDown() {
        if (previous == null) {
            System.clearProperty(ConfigDirs.CACHE_DIR_PROPERTY);
        } else {
            System.setProperty(ConfigDirs.CACHE_DIR_PROPERTY, previous);
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028"})
    void anotherParserReadsWhatTheFirstParsed() {
        List<SourceFile> first = parse(new ProjectSourceParser());

        List<SourceFile> second = parse(new ProjectSourceParser());

        // Parsing gives every tree a new id, so equal ids mean the trees were read back.
        assertThat(ids(second)).isEqualTo(ids(first));
        assertThat(text(second)).isEqualTo(text(parse(ProjectSourceParser.uncached())));
        assertThat(second)
                .extracting(Object::getClass)
                .isEqualTo(first.stream().map(Object::getClass).toList());
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.1"})
    void anyChangedFileMeansParsingAgain() throws IOException {
        List<SourceFile> first = parse(new ProjectSourceParser());
        write("src/main/java/demo/B.java", "package demo;\n\npublic class B { int x; }\n");

        List<SourceFile> second = parse(new ProjectSourceParser());

        assertThat(ids(second)).doesNotContainAnyElementsOf(ids(first));
        assertThat(text(second)).anyMatch(s -> s.contains("int x"));
        assertThat(saved()).hasSize(1);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.2"})
    void aDamagedEntryIsParsedAgain() throws IOException {
        List<SourceFile> first = parse(new ProjectSourceParser());
        Files.writeString(saved().getFirst(), "damaged");

        List<SourceFile> second = parse(new ProjectSourceParser());

        assertThat(text(second)).isEqualTo(text(first));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.2"})
    void onlyTheOwnerCanReadTheEntries() throws IOException {
        parse(new ProjectSourceParser());

        if (cache.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(cache.resolve("lst"))))
                    .isEqualTo("rwx------");
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.3"})
    void nothingIsSavedWhenTheCacheIsDisabled() throws IOException {
        System.setProperty(ParsedSourcesCache.DISABLE_PROPERTY, "true");
        try {
            parse(new ProjectSourceParser());
        } finally {
            System.clearProperty(ParsedSourcesCache.DISABLE_PROPERTY);
        }

        assertThat(saved()).isEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.1"})
    void aChangedFileOutsideTheProjectMeansParsingAgain(@TempDir Path outside) throws IOException {
        Path parent = Files.writeString(outside.resolve("pom.xml"), "<project/>");
        Path absent = outside.resolve("settings.xml");
        ProjectInfo info = withScanInputs(parent, absent);
        List<SourceFile> first = new ProjectSourceParser().parse(project, info);
        assertThat(ids(new ProjectSourceParser().parse(project, info))).isEqualTo(ids(first));

        Files.writeString(parent, "<project></project>");

        assertThat(ids(new ProjectSourceParser().parse(project, info))).doesNotContainAnyElementsOf(ids(first));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.1"})
    void aChangedParentPomOutsideTheProjectGivesANewMavenModel(@TempDir Path workspace) throws IOException {
        Path root = Files.createDirectories(workspace.resolve("child"));
        Path parent = workspace.resolve("pom.xml");
        String parentPom = """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>demo</groupId>
              <artifactId>parent</artifactId>
              <version>1</version>
              <packaging>pom</packaging>
              <properties><colour>%s</colour></properties>
            </project>
            """;
        Files.writeString(parent, parentPom.formatted("red"));
        Files.writeString(root.resolve("pom.xml"), """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <parent>
                <groupId>demo</groupId>
                <artifactId>parent</artifactId>
                <version>1</version>
              </parent>
              <artifactId>child</artifactId>
            </project>
            """);
        assertThat(colour(new ProjectSourceParser().parse(root, ProjectLoader.load(root))))
                .isEqualTo("red");

        Files.writeString(parent, parentPom.formatted("green"));

        assertThat(colour(new ProjectSourceParser().parse(root, ProjectLoader.load(root))))
                .isEqualTo("green");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.1"})
    void aBuildFileEditedOutsideTheSourcesChangesTheStamp(@TempDir Path outside) throws IOException {
        Path parent = Files.writeString(outside.resolve("pom.xml"), "<project/>");
        ProjectInfo info = withScanInputs(parent);
        LstStore store = new LstStore(cache.resolve("lst"));
        String before = store.stamp(info);

        Files.writeString(parent, "<project></project>");

        assertThat(store.stamp(info)).isNotEqualTo(before);
    }

    private static String colour(List<SourceFile> sources) {
        return sources.stream()
                .flatMap(s -> s.getMarkers().findFirst(MavenResolutionResult.class).stream())
                .map(r -> r.getPom().getProperties().get("colour"))
                .findFirst()
                .orElseThrow();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.2"})
    void aLinkInPlaceOfAnEntryDirectoryIsNotFollowed(@TempDir Path elsewhere) throws IOException {
        parse(new ProjectSourceParser());
        Path entry = saved().getFirst().getParent();
        for (Path file : saved()) {
            Files.delete(file);
        }
        try (Stream<Path> files = Files.list(entry)) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
        }
        Files.delete(entry);
        Path keep = Files.writeString(elsewhere.resolve("keep.txt"), "keep");
        Files.createSymbolicLink(entry, elsewhere);

        parse(new ProjectSourceParser());

        assertThat(keep).exists();
        try (Stream<Path> files = Files.list(elsewhere)) {
            assertThat(files).containsExactly(keep);
        }
    }

    private ProjectInfo withScanInputs(Path... files) {
        ProjectInfo info = ProjectInfo.ofDirectory(project.resolve("src/main/java"), null);
        return new ProjectInfo(
                info.modules(),
                info.buildFiles(),
                info.buildFileMarkers(),
                info.markers(),
                ScanInputs.of(List.of(files)),
                info.wholeDirectory(),
                null,
                info.rootDir());
    }

    private List<SourceFile> parse(ProjectSourceParser parser) {
        return parser.parse(
                project,
                new ProjectInfo(
                        List.of(),
                        List.of(project.resolve("src/main/java")),
                        List.of(project.resolve("src/test/resources"), project),
                        List.of(),
                        List.of()));
    }

    private List<Path> saved() throws IOException {
        if (!Files.isDirectory(cache.resolve("lst"))) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(cache.resolve("lst"))) {
            return files.filter(f -> f.toString().endsWith(".lst")).toList();
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static List<Object> ids(List<SourceFile> sources) {
        return sources.stream().<Object>map(SourceFile::getId).toList();
    }

    private static List<String> text(List<SourceFile> sources) {
        return sources.stream()
                .map(s -> s.getSourcePath() + "\n" + s.printAll())
                .toList();
    }

    private void write(String path, String content) throws IOException {
        Path file = project.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
