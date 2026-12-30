package io.github.atunkodev.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunConfigListTest {

    @Test
    @SVCs({"atunko:SVC_CORE_0008"})
    void bothYamlExtensionsAreListed(@TempDir Path dir) throws IOException {
        Path first = Files.createFile(dir.resolve("a.yaml"));
        Path second = Files.createFile(dir.resolve("b.yml"));
        Files.createFile(dir.resolve("c.txt"));

        assertThat(new RunConfigService().list(dir)).containsExactly(first, second);
        assertThat(new RunConfigService().list(dir.resolve("missing"))).isEmpty();
    }
}
