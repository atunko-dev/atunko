package io.github.atunkodev.core.lst;

import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.ProjectSourceParser;
import io.github.reqstool.annotations.Requirements;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.openrewrite.SourceFile;

/** Reports what saving a project's LSTs costs, for each encoding and layout. */
@Requirements({"atunko:CORE_0026.2"})
public final class LstMeasurement {

    /** One document for the whole project, or one file per source. */
    public enum Layout {
        ONE_DOCUMENT,
        FILE_PER_SOURCE
    }

    /** One way of saving; {@code faithful} means the new JVM saw the same paths, text and types. */
    public record Row(
            LstCodec.Encoding encoding,
            boolean gzip,
            Layout layout,
            long writeMillis,
            long loadMillis,
            long bytes,
            boolean faithful) {}

    public record Report(int sources, long parseMillis, List<Row> rows) {

        public String format() {
            StringBuilder out = new StringBuilder();
            out.append(String.format(Locale.ROOT, "sources: %d, parse: %d ms%n", sources, parseMillis));
            out.append("| encoding | layout | write ms | load ms | MB | faithful |\n");
            out.append("|---|---|---|---|---|---|\n");
            for (Row row : rows) {
                out.append(String.format(
                        Locale.ROOT,
                        "| %s%s | %s | %d | %d | %.1f | %s |%n",
                        row.encoding(),
                        row.gzip() ? "+gzip" : "",
                        row.layout(),
                        row.writeMillis(),
                        row.loadMillis(),
                        row.bytes() / 1_000_000.0,
                        row.faithful() ? "yes" : "NO"));
            }
            return out.toString();
        }
    }

    private LstMeasurement() {}

    /** Parses the project once, then saves it in every way and loads each result in a new JVM. */
    public static Report measure(Path projectDir, ProjectInfo project, Path workDir) {
        long start = System.nanoTime();
        List<SourceFile> sources = ProjectSourceParser.uncached().parse(projectDir, project);
        long parseMillis = millisSince(start);

        List<Row> rows = new ArrayList<>();
        for (LstCodec.Encoding encoding : LstCodec.Encoding.values()) {
            for (boolean gzip : new boolean[] {false, true}) {
                for (Layout layout : Layout.values()) {
                    rows.add(measure(sources, encoding, gzip, layout, workDir));
                }
            }
        }
        return new Report(sources.size(), parseMillis, rows);
    }

    private static Row measure(
            List<SourceFile> sources, LstCodec.Encoding encoding, boolean gzip, Layout layout, Path workDir) {
        LstCodec codec = new LstCodec(encoding, gzip);
        List<List<SourceFile>> documents = layout == Layout.ONE_DOCUMENT
                ? List.of(sources)
                : sources.stream().map(List::of).toList();
        try {
            Path dir = Files.createDirectories(workDir.resolve(encoding + "-" + gzip + "-" + layout));
            List<Path> files = new ArrayList<>();
            long start = System.nanoTime();
            for (int i = 0; i < documents.size(); i++) {
                Path file = dir.resolve(i + ".lst");
                codec.write(documents.get(i), file);
                files.add(file);
            }
            long writeMillis = millisSince(start);
            long bytes = 0;
            for (Path file : files) {
                bytes += Files.size(file);
            }
            LstLoadProbe.Loaded loaded = LstLoadProbe.load(encoding, gzip, files);
            boolean faithful =
                    loaded.sources() == sources.size() && loaded.checksum() == LstLoadProbe.checksum(sources);
            return new Row(encoding, gzip, layout, writeMillis, loaded.millis(), bytes, faithful);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static long millisSince(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    private static List<Path> paths(String joined) {
        return Arrays.stream(joined.split(File.pathSeparator))
                .filter(entry -> !entry.isBlank())
                .map(Path::of)
                .toList();
    }

    /**
     * Arguments: compile class path, source directories (both path separated), a directory for the output and the
     * project directory that source paths are relative to.
     */
    public static void main(String[] args) {
        List<Path> classpath = paths(args[0]).stream().filter(Files::exists).toList();
        ProjectInfo project = new ProjectInfo(classpath, paths(args[1]));
        System.out.println(measure(Path.of(args[3]), project, Path.of(args[2])).format());
    }
}
