package io.github.atunkodev.core.lst;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.ProjectSourceParser;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.SourceFile;
import org.openrewrite.internal.InMemoryLargeSourceSet;
import org.openrewrite.java.ChangeType;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.maven.ChangeProjectVersion;
import org.openrewrite.maven.tree.MavenResolutionResult;

class LstCodecTest {

    @TempDir
    static Path project;

    private static List<SourceFile> parsed;

    @BeforeAll
    static void parse() throws IOException {
        write("src/main/java/demo/Names.java", """
            package demo;

            import java.util.ArrayList;
            import java.util.List;

            /** Names, with a generic and a self-referencing type. */
            public class Names<T extends Comparable<T>> {
                private final List<String> values = new ArrayList<>();

                public Names<T> add(String value) {
                    values.add(value); // keep me
                    return this;
                }
            }
            """);
        write("src/main/java/demo/App.java", """
            package demo;

            import java.util.List;

            public class App {
                @SuppressWarnings("unused")
                public static void main(String[] args) {
                    Names<String> names = new Names<String>().add("a");
                    List<Integer> numbers = List.of(1, 2);
                    numbers.stream().map(n -> n + 1).forEach(System.out::println);
                }
            }
            """);
        write("pom.xml", """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>demo</groupId>
              <artifactId>demo</artifactId>
              <version>1.0</version>
            </project>
            """);
        write("build.gradle", "plugins {\n    id 'java' // build\n}\n\ndependencies {\n}\n");
        write("settings.gradle.kts", "rootProject.name = \"demo\"\n");
        write("src/main/resources/beans.xml", "<beans>\n  <!-- c -->\n  <bean id=\"a\"/>\n</beans>\n");
        write("src/main/resources/application.yml", "server:\n  port: 8080 # http\n");
        write("src/main/resources/data.json", "{\n  \"name\": \"demo\",\n  \"tags\": [1, true, null]\n}\n");
        write("src/main/resources/app.properties", "# comment\nname = demo\n");

        ProjectInfo info = new ProjectInfo(
                List.of(),
                List.of(project.resolve("src/main/java")),
                List.of(project.resolve("src/main/resources")),
                List.of(),
                List.of(),
                List.of(
                        project.resolve("pom.xml"),
                        project.resolve("build.gradle"),
                        project.resolve("settings.gradle.kts")));
        parsed = new ProjectSourceParser().parse(project, info);
    }

    @ParameterizedTest
    @CsvSource({"JSON,false", "JSON,true", "SMILE,false", "SMILE,true"})
    @SVCs({"atunko:SVC_CORE_0026.1"})
    void loadedSourcesBehaveLikeParsedOnes(LstCodec.Encoding encoding, boolean gzip, @TempDir Path out) {
        Path file = out.resolve("lst");
        new LstCodec(encoding, gzip).write(parsed, file);

        List<SourceFile> loaded = new LstCodec(encoding, gzip).read(file);

        assertThat(loaded).hasSameSizeAs(parsed).hasSize(9);
        for (int i = 0; i < parsed.size(); i++) {
            assertThat(loaded.get(i).getClass()).isEqualTo(parsed.get(i).getClass());
            assertThat(loaded.get(i).getSourcePath()).isEqualTo(parsed.get(i).getSourcePath());
            assertThat(loaded.get(i).printAll()).isEqualTo(parsed.get(i).printAll());
            assertThat(markerTypes(loaded.get(i))).isEqualTo(markerTypes(parsed.get(i)));
        }
        assertThat(markerTypes(loaded.stream()
                        .filter(f -> f.getSourcePath().endsWith("pom.xml"))
                        .findFirst()
                        .orElseThrow()))
                .contains(MavenResolutionResult.class.getName());
        Recipe version = new ChangeProjectVersion("demo", "demo", "2.0", null);
        assertThat(run(version, loaded)).isNotEmpty().isEqualTo(run(version, parsed));
        assertThat(typesOf(loaded)).isNotEmpty().isEqualTo(typesOf(parsed));
        Recipe rename = new ChangeType("demo.Names", "demo.Labels", false);
        assertThat(run(rename, loaded)).isNotEmpty().isEqualTo(run(rename, parsed));
    }

    @Test
    void finishesTheWriteWhenTheCallerIsInterrupted(@TempDir Path out) {
        LstCodec codec = new LstCodec(LstCodec.Encoding.SMILE, true);
        Path file = out.resolve("lst");

        Thread.currentThread().interrupt();
        codec.write(parsed, file);

        assertThat(Thread.interrupted()).isTrue();
        assertThat(codec.read(file)).hasSameSizeAs(parsed);
    }

    private static void write(String path, String content) throws IOException {
        Path file = project.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static List<String> markerTypes(SourceFile source) {
        return source.getMarkers().getMarkers().stream()
                .map(m -> m.getClass().getName())
                .toList();
    }

    /** The type signature of every identifier, method call and class declaration, in order. */
    private static List<String> typesOf(List<SourceFile> sources) {
        List<String> types = new ArrayList<>();
        for (SourceFile source : sources) {
            if (source instanceof J.CompilationUnit unit) {
                unit.getTypesInUse().getTypesInUse().stream()
                        .map(String::valueOf)
                        .sorted()
                        .forEach(types::add);
                unit.getClasses().forEach(c -> {
                    JavaType.FullyQualified type = TypeUtils.asFullyQualified(c.getType());
                    if (type != null) {
                        type.getMethods().forEach(m -> types.add(m.toString()));
                        type.getMembers().forEach(m -> types.add(m.toString()));
                    }
                });
            }
        }
        return types;
    }

    private static List<String> run(Recipe recipe, List<SourceFile> sources) {
        return recipe
                .run(new InMemoryLargeSourceSet(sources), new InMemoryExecutionContext())
                .getChangeset()
                .getAllResults()
                .stream()
                .map(result -> result.getAfter().printAll())
                .sorted()
                .toList();
    }
}
