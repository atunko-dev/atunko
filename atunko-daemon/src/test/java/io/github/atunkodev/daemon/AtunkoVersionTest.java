package io.github.atunkodev.daemon;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtunkoVersionTest {

    @Test
    @SVCs({"atunko:SVC_CORE_0023.10"})
    void aSnapshotVersionCarriesTheBuild() {
        assertThat(AtunkoVersion.identity("0.1.0-SNAPSHOT")).matches("0\\.1\\.0-SNAPSHOT\\+[0-9a-f]+");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0023.10"})
    void aRebuiltSnapshotGetsAnotherIdentity(@TempDir Path dir) throws IOException {
        Path jar = Files.createFile(dir.resolve("atunko.jar"));
        String classPath = System.getProperty("java.class.path");
        System.setProperty("java.class.path", jar.toString());
        try {
            Files.setLastModifiedTime(jar, FileTime.fromMillis(1_000));
            String first = AtunkoVersion.identity("0.1.0-SNAPSHOT");
            assertThat(AtunkoVersion.identity("0.1.0-SNAPSHOT")).isEqualTo(first);

            Files.setLastModifiedTime(jar, FileTime.fromMillis(2_000));
            assertThat(AtunkoVersion.identity("0.1.0-SNAPSHOT")).isNotEqualTo(first);
        } finally {
            System.setProperty("java.class.path", classPath);
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0023.10"})
    void aReleaseVersionIsUsedAsIs() {
        assertThat(AtunkoVersion.identity("1.2.3")).isEqualTo("1.2.3");
    }
}
