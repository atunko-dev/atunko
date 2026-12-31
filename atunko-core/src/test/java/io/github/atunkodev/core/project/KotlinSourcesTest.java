package io.github.atunkodev.core.project;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.internal.InMemoryLargeSourceSet;
import org.openrewrite.java.ChangeMethodName;

class KotlinSourcesTest {

    @TempDir
    Path dir;

    @Test
    @SVCs({"atunko:SVC_CORE_0031", "atunko:SVC_CORE_0031.1"})
    void renamingAJavaMethodRenamesItsKotlinCall() throws IOException {
        Path java = write("src/main/java/a/Foo.java", """
            package a;

            public class Foo {
                public void old() {}
            }
            """);
        write("src/main/kotlin/b/Bar.kt", """
            package b

            import a.Foo

            fun go(foo: Foo) {
                foo.old()
            }
            """);
        String classes = dir.resolve("target/classes").toString();
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes, java.toString()))
                .isZero();
        ProjectInfo info = new ProjectInfo(
                List.of(new ProjectModule(dir, SourceSetConvention.complete(dir, List.of()), List.of())),
                List.of(),
                Map.of(),
                List.of(),
                ScanInputs.NONE,
                false,
                null,
                null);
        ParsedSources parsed = ProjectSourceParser.uncached().parseWithCapabilities(dir, info);

        assertThat(parsed.has(SourceCapability.JAVA)).isTrue();
        var results = new ChangeMethodName("a.Foo old()", "renamed", false, false)
                .run(new InMemoryLargeSourceSet(parsed.sources()), new InMemoryExecutionContext())
                .getChangeset()
                .getAllResults();
        assertThat(results)
                .extracting(r -> r.getAfter())
                .extracting(SourceFile::printAll)
                .anySatisfy(source -> assertThat(source).contains("foo.renamed()"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0031"})
    void aKotlinDirectoryCreatedDuringASessionIsFoundByTheNextRun() throws IOException {
        write("src/main/java/a/Foo.java", "package a; public class Foo {}");
        ProjectScanner scanner = root -> new ProjectInfo(
                List.of(new ProjectModule(root, SourceSetConvention.complete(root, List.of()), List.of())),
                List.of(),
                Map.of(),
                List.of(),
                ScanInputs.NONE,
                false,
                null,
                null);
        ProjectInfo scanned = scanner.scan(dir);
        ParsedSourcesCache cache = new ParsedSourcesCache(ProjectSourceParser.uncached(), true, scanner);
        assertThat(cache.get(dir, scanned).sources()).hasSize(1);

        write("src/main/kotlin/b/Bar.kt", "package b");

        assertThat(cache.get(dir, scanned).sources()).hasSize(2);
    }

    private Path write(String file, String content) throws IOException {
        Path path = dir.resolve(file);
        Files.createDirectories(path.getParent());
        return Files.writeString(path, content);
    }
}
