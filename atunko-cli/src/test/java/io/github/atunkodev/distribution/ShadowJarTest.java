package io.github.atunkodev.distribution;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;

/** Compares the shadow JAR with the libraries it is built from. */
@SVCs({"atunko:SVC_CLI_0006.2"})
class ShadowJarTest {

    private static final String TYPE_TABLE = "META-INF/rewrite/classpath.tsv.gz";
    private static final Pattern DOCUMENT_END = Pattern.compile("(?m)^(---|\\.\\.\\.)\\s*$");
    private static final Pattern RECIPE_NAME = Pattern.compile("(?m)^name:\\s*(\\S+)");

    private static final File SHADOW_JAR = new File(System.getProperty("atunko.shadow-jar"));
    private static final List<File> LIBRARIES = Stream.of(
                    System.getProperty("atunko.libraries").split(File.pathSeparator))
            .map(File::new)
            .filter(file -> file.getName().endsWith(".jar"))
            .toList();

    @Test
    void keepsEveryServiceRegistration() throws IOException {
        assertKeepsAll(
                ShadowJarTest::isService,
                (jar, entry) -> text(jar, entry)
                        .lines()
                        .map(line -> line.replaceAll("#.*", "").strip())
                        .filter(line -> !line.isEmpty())
                        .map(line -> entry.getName() + ": " + line)
                        .collect(Collectors.toSet()));
    }

    @Test
    void keepsEveryDeclarativeRecipe() throws IOException {
        assertKeepsAll(
                ShadowJarTest::isRewriteYaml,
                (jar, entry) -> DOCUMENT_END
                        .splitAsStream(text(jar, entry))
                        .filter(document -> document.contains("specs.openrewrite.org/v1beta/recipe"))
                        .flatMap(document ->
                                RECIPE_NAME.matcher(document).results().map(match -> match.group(1)))
                        .collect(Collectors.toSet()));
    }

    @Test
    void keepsEveryTypeTable() throws IOException {
        assertKeepsAll(TYPE_TABLE::equals, ShadowJarTest::typeTableArtifacts);
    }

    @Test
    void containsMergedResourcesOnce() throws IOException {
        try (JarFile jar = new JarFile(SHADOW_JAR)) {
            assertThat(jar.stream()
                            .map(JarEntry::getName)
                            .filter(name -> isService(name) || isRewriteYaml(name) || name.equals(TYPE_TABLE)))
                    .isNotEmpty()
                    .doesNotHaveDuplicates();
        }
    }

    private static boolean isService(String name) {
        return name.startsWith("META-INF/services/") && !name.endsWith("/");
    }

    private static boolean isRewriteYaml(String name) {
        return name.startsWith("META-INF/rewrite/") && name.endsWith(".yml");
    }

    private static void assertKeepsAll(Predicate<String> resource, Reader reader) throws IOException {
        Set<String> expected = new TreeSet<>();
        for (File library : LIBRARIES) {
            expected.addAll(read(library, resource, reader));
        }
        assertThat(expected).isNotEmpty();
        assertThat(read(SHADOW_JAR, resource, reader)).containsAll(expected);
    }

    private static Set<String> read(File file, Predicate<String> resource, Reader reader) throws IOException {
        Set<String> found = new TreeSet<>();
        try (JarFile jar = new JarFile(file)) {
            for (JarEntry entry :
                    jar.stream().filter(e -> resource.test(e.getName())).toList()) {
                found.addAll(reader.read(jar, entry));
            }
        }
        return found;
    }

    private static String text(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream in = jar.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** The {@code group:artifact:version} of each row, where only the first row may be a header. */
    private static Set<String> typeTableArtifacts(JarFile jar, JarEntry entry) throws IOException {
        Set<String> artifacts = new TreeSet<>();
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(jar.getInputStream(entry)), StandardCharsets.UTF_8))) {
            assertThat(in.readLine()).startsWith("groupId\t");
            String line;
            while ((line = in.readLine()) != null) {
                String[] columns = line.split("\t", 4);
                artifacts.add(columns[0] + ":" + columns[1] + ":" + columns[2]);
            }
        }
        assertThat(artifacts).doesNotContain("groupId:artifactId:version");
        return artifacts;
    }

    @FunctionalInterface
    private interface Reader {
        Set<String> read(JarFile jar, JarEntry entry) throws IOException;
    }
}
