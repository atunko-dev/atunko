package io.github.atunkodev.tui;

import io.github.reqstool.annotations.Requirements;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.util.logging.Logger;

/**
 * Keeps stderr off the terminal while the UI draws on it: log records and JVM warnings written there end up on top of
 * the screen. Log records still reach the file given with {@code --log-file}.
 */
@Requirements({"atunko:TUI_0001.33"})
final class TerminalGuard implements AutoCloseable {

    private final PrintStream stderr = System.err;
    private final Logger root = Logger.getLogger("");
    private final List<Handler> consoleHandlers = Arrays.stream(root.getHandlers())
            .filter(ConsoleHandler.class::isInstance)
            .toList();

    private TerminalGuard() {
        warnAboutUnsafeNow();
        consoleHandlers.forEach(root::removeHandler);
        System.setErr(new PrintStream(OutputStream.nullOutputStream()));
    }

    /**
     * Java 24 and later warn once about the first memory access through {@code sun.misc.Unsafe}, which a library does
     * during a run. The warning bypasses {@code System.err}, so it is provoked before the UI takes over the terminal.
     */
    private static void warnAboutUnsafeNow() {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field instance = unsafeClass.getDeclaredField("theUnsafe");
            instance.setAccessible(true);
            unsafeClass
                    .getMethod("objectFieldOffset", Field.class)
                    .invoke(instance.get(null), Probe.class.getDeclaredField("field"));
        } catch (ReflectiveOperationException | RuntimeException e) {
            // No such method to warn about
        }
    }

    private static final class Probe {
        @SuppressWarnings("unused")
        private int field;
    }

    static TerminalGuard silence() {
        return new TerminalGuard();
    }

    @Override
    public void close() {
        System.setErr(stderr);
        consoleHandlers.forEach(root::addHandler);
    }
}
