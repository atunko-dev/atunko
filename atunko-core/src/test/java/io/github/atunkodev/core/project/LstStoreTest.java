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
