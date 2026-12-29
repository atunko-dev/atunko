package io.github.atunkodev.core.project;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.openrewrite.SourceFile;

/** Writes small projects to disk. */
final class TestProject {

    private final Path dir;

    TestProject(Path dir) {
        this.dir = dir;
    }

    TestProject file(String path, String content) {
        try {
            Path file = dir.resolve(path);
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    String read(String path) {
        try {
            return Files.readString(dir.resolve(path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Path dir() {
        return dir;
    }

    /** Two modules that were never built: {@code app} uses {@code lib}, only {@code lib} uses commons-io. */
    static TestProject maven(Path dir) {
        return new TestProject(dir)
                .file("pom.xml", """
                    <project>
                      <modelVersion>4.0.0</modelVersion>
                      <groupId>com.example</groupId>
                      <artifactId>root</artifactId>
                      <version>1.0</version>
                      <packaging>pom</packaging>
                      <modules>
                        <module>lib</module>
                        <module>app</module>
                      </modules>
                      <properties>
                        <maven.compiler.release>17</maven.compiler.release>
                      </properties>
                    </project>
                    """)
                .file("lib/pom.xml", modulePom("lib", """
                      <dependencies>
                        <dependency>
                          <groupId>commons-io</groupId>
                          <artifactId>commons-io</artifactId>
                          <version>2.11.0</version>
                        </dependency>
                        <dependency>
                          <groupId>junit</groupId>
                          <artifactId>junit</artifactId>
                          <version>4.13.1</version>
                          <scope>test</scope>
                        </dependency>
                      </dependencies>
                    """))
                .file("app/pom.xml", modulePom("app", """
                      <dependencies>
                        <dependency>
                          <groupId>com.example</groupId>
                          <artifactId>lib</artifactId>
                          <version>1.0</version>
                        </dependency>
                      </dependencies>
                      <build>
                        <sourceDirectory>${project.basedir}/java</sourceDirectory>
                      </build>
                    """))
                .file("lib/src/main/java/com/example/lib/Files.java", """
                    package com.example.lib;

                    import org.apache.commons.io.IOUtils;

                    public class Files {
                        public String separator() {
                            return IOUtils.LINE_SEPARATOR;
                        }
                    }
                    """)
                .file("lib/src/main/resources/lib.properties", "key=value\n")
                .file("lib/src/main/resources/template/pom.xml", "<project><artifactId>data</artifactId></project>\n")
                .file("lib/src/test/java/com/example/lib/FilesTest.java", """
                    package com.example.lib;

                    import org.junit.Test;

                    public class FilesTest {
                        @Test
                        public void test() {}
                    }
                    """)
                .file("lib/src/it/java/com/example/lib/FilesIT.java", """
                    package com.example.lib;

                    public class FilesIT {}
                    """)
                .file("lib/target/generated-sources/gen/com/example/lib/Generated.java", """
                    package com.example.lib;

                    public class Generated {}
                    """)
                .file("app/java/com/example/app/App.java", """
                    package com.example.app;

                    import com.example.lib.Files;
                    import com.example.lib.Generated;

                    public class App {
                        Generated generated;

                        public String run() {
                            return new Files().separator();
                        }
                    }
                    """);
    }

    private static String modulePom(String name, String body) {
        return """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <parent>
                <groupId>com.example</groupId>
                <artifactId>root</artifactId>
                <version>1.0</version>
              </parent>
              <artifactId>%s</artifactId>
            %s</project>
            """.formatted(name, body.indent(-8).indent(2).stripTrailing() + "\n");
    }

    /** Two modules, of which only {@code lib} uses commons-io; one version literal, one in gradle.properties. */
    static TestProject gradle(Path dir) {
        TestProject project = new TestProject(dir)
                .file("settings.gradle", "rootProject.name = 'sample'\ninclude 'lib', 'app'\n")
                .file("gradle.properties", "junitVersion=4.13.1\n")
                .file("gradle/libs.versions.toml", "[versions]\nguava = \"33.0.0-jre\"\n")
                .file("lib/build.gradle", """
                    plugins {
                        id 'java-library'
                    }

                    repositories {
                        mavenCentral()
                    }

                    java {
                        sourceCompatibility = JavaVersion.VERSION_17
                    }

                    dependencies {
                        implementation 'commons-io:commons-io:2.11.0'
                        testImplementation "junit:junit:$junitVersion"
                    }
                    """)
                .file("app/build.gradle", """
                    plugins {
                        id 'java'
                    }

                    repositories {
                        mavenCentral()
                    }

                    dependencies {
                        implementation project(':lib')
                    }
                    """)
                .file("lib/src/main/java/com/example/lib/Files.java", """
                    package com.example.lib;

                    import org.apache.commons.io.IOUtils;

                    public class Files {
                        public String separator() {
                            return IOUtils.LINE_SEPARATOR;
                        }
                    }
                    """)
                .file("lib/src/integrationTest/java/com/example/lib/FilesIT.java", """
                    package com.example.lib;

                    public class FilesIT {}
                    """)
                .file("app/src/main/java/com/example/app/App.java", """
                    package com.example.app;

                    import com.example.lib.Files;

                    public class App {
                        public String run() {
                            return new Files().separator();
                        }
                    }
                    """);
        // The Gradle version this repository uses is available; any other would have to be downloaded.
        String wrapper = "gradle/wrapper/gradle-wrapper.properties";
        return project.file(wrapper, new TestProject(Path.of("..")).read(wrapper));
    }

    static SourceFile source(ParsedSources parsed, String path) {
        return parsed.sources().stream()
                .filter(s -> s.getSourcePath().equals(Path.of(path)))
                .findFirst()
                .orElseThrow(() -> new AssertionError(path + " not in "
                        + parsed.sources().stream()
                                .map(SourceFile::getSourcePath)
                                .toList()));
    }
}
