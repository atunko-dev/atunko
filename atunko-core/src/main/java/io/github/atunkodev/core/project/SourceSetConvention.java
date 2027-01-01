package io.github.atunkodev.core.project;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds source sets that the build model does not list, such as {@code src/integrationTest/java}. Neither Gradle's IDE
 * model nor a pom names them in a common way, but their location is a convention.
 */
final class SourceSetConvention {

    private SourceSetConvention() {}

    /** The given source sets, followed by those found in {@code src} that they do not cover. */
    static List<SourceSet> complete(Path moduleDir, List<SourceSet> known) {
        Set<Path> covered = new HashSet<>();
        for (SourceSet set : known) {
            covered.addAll(set.javaDirs());
            covered.addAll(set.resourceDirs());
        }
        // The widest classpath the module has: which one an additional source set uses is not known.
        List<Path> classpath =
                known.stream().flatMap(s -> s.classpath().stream()).distinct().toList();

        List<SourceSet> all = new ArrayList<>(known);
        for (Path dir : children(moduleDir.resolve("src"))) {
            List<Path> java = new ArrayList<>(uncovered(dir.resolve("java"), covered));
            java.addAll(uncovered(dir.resolve("kotlin"), covered));
            List<Path> resources = uncovered(dir.resolve("resources"), covered);
            if (!java.isEmpty() || !resources.isEmpty()) {
                all.add(new SourceSet(dir.getFileName().toString(), java, List.of(), resources, classpath));
            }
        }
        return all;
    }

    private static List<Path> uncovered(Path dir, Set<Path> covered) {
        return Files.isDirectory(dir) && !covered.contains(dir) ? List.of(dir) : List.of();
    }

    private static List<Path> children(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.filter(Files::isDirectory).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
