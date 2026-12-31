package io.github.atunkodev.core.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class UnifiedDiffTest {

    private static String diff(String before, String after) {
        return UnifiedDiff.of(new FileChange(Path.of("a.txt"), before, after));
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0011"})
    void finalLineTerminatorIsNotALineOfItsOwn() {
        assertThat(diff("a\n", "b\n")).isEqualTo("--- a/a.txt\n+++ b/a.txt\n@@ -1,1 +1,1 @@\n-a\n+b");
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0011"})
    void removedFinalLineTerminatorIsShown() {
        assertThat(diff("a\n", "a")).endsWith("-a\n+a\n\\ No newline at end of file");
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0011"})
    void changedLineEndingsAreShown() {
        assertThat(diff("a\r\n", "a\n")).endsWith("-a\r\n+a");
    }

    @Test
    @SVCs({"atunko:SVC_CLI_0011"})
    void emptyFileCreatedOrDeletedIsNamed() {
        assertThat(diff(null, "")).isEqualTo("--- /dev/null\n+++ b/a.txt");
        assertThat(diff("", null)).isEqualTo("--- a/a.txt\n+++ /dev/null");
    }
}
