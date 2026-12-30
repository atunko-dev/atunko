package io.github.atunkodev.core.lst;

import io.github.reqstool.annotations.Requirements;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import org.openrewrite.SourceFile;
import org.openrewrite.java.tree.J;

/**
 * Loads saved LSTs in a fresh JVM, which is what a new command line invocation would do: nothing has been parsed, no
 * type is cached and no class is warm.
 */
@Requirements({"atunko:CORE_0026", "atunko:CORE_0026.2"})
public final class LstLoadProbe {

    /** What the other JVM saw: how long loading took, how many sources it got and what they looked like. */
    public record Loaded(long millis, int sources, long checksum) {}

    private static final String PREFIX = "lst-loaded ";

    private LstLoadProbe() {}

    /** Loads the files, in order, in a new JVM with this JVM's class path. */
    public static Loaded load(LstCodec.Encoding encoding, boolean gzip, List<Path> files) {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(LstLoadProbe.class.getName());
        command.add(encoding.name());
        command.add(Boolean.toString(gzip));
        files.forEach(file -> command.add(file.toAbsolutePath().toString()));
        try {
            Process process = new ProcessBuilder(command)
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start();
            Loaded loaded = null;
            try (BufferedReader out =
                    new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line = out.readLine(); line != null; line = out.readLine()) {
                    if (line.startsWith(PREFIX)) {
                        String[] parts = line.substring(PREFIX.length()).split(" ", -1);
                        loaded = new Loaded(
                                Long.parseLong(parts[0]), Integer.parseInt(parts[1]), Long.parseLong(parts[2]));
                    }
                }
            }
            int exit = process.waitFor();
            if (exit != 0 || loaded == null) {
                throw new IllegalStateException("Loading LSTs in a new JVM failed with exit code " + exit);
            }
            return loaded;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while loading LSTs in a new JVM", e);
        }
    }

    /** A checksum over every source's path, printed text and, for Java, the types it uses. */
    public static long checksum(List<SourceFile> sources) {
        CRC32 crc = new CRC32();
        for (SourceFile source : sources) {
            update(crc, source.getSourcePath().toString());
            update(crc, source.printAll());
            if (source instanceof J.CompilationUnit unit) {
                unit.getTypesInUse().getTypesInUse().stream()
                        .map(String::valueOf)
                        .sorted()
                        .forEach(type -> update(crc, type));
            }
        }
        return crc.getValue();
    }

    private static void update(CRC32 crc, String value) {
        crc.update(value.getBytes(StandardCharsets.UTF_8));
    }

    /** Arguments: encoding, gzip, then the files to load. */
    public static void main(String[] args) {
        long start = System.nanoTime();
        LstCodec codec = new LstCodec(LstCodec.Encoding.valueOf(args[0]), Boolean.parseBoolean(args[1]));
        List<SourceFile> sources = new ArrayList<>();
        for (int i = 2; i < args.length; i++) {
            sources.addAll(codec.read(Path.of(args[i])));
        }
        long millis = (System.nanoTime() - start) / 1_000_000;
        System.out.println(PREFIX + millis + " " + sources.size() + " " + checksum(sources));
    }
}
