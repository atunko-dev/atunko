package io.github.atunkodev.tui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.PrintStream;
import java.util.logging.Handler;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class TerminalGuardTest {

    @Test
    @SVCs({"atunko:SVC_TUI_0001.33"})
    void stderrAndConsoleLoggingAreSilencedAndRestored() {
        PrintStream stderr = System.err;
        Handler[] handlers = Logger.getLogger("").getHandlers();

        try (TerminalGuard guard = TerminalGuard.silence()) {
            assertThat(guard).isNotNull();
            assertThat(System.err).isNotSameAs(stderr);
            assertThat(Logger.getLogger("").getHandlers())
                    .noneMatch(java.util.logging.ConsoleHandler.class::isInstance);
        }

        assertThat(System.err).isSameAs(stderr);
        assertThat(Logger.getLogger("").getHandlers()).containsExactlyInAnyOrder(handlers);
    }
}
