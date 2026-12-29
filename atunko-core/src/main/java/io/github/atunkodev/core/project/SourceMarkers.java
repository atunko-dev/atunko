package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.java.marker.JavaSourceSet;
import org.openrewrite.marker.Marker;
import org.openrewrite.marker.Markers;

/** Tells recipes where in the project a file belongs, in the form OpenRewrite's own build plugins do. */
@Requirements({"atunko:CORE_0025.3"})
final class SourceMarkers {

    /** A directory of a source set; {@code marker} is {@code null} when nothing is known about the module. */
    private record SourceDir(
            Path dir, boolean generated, @Nullable Marker marker) {}

    private record ModuleDir(Path dir, List<Marker> markers) {}

    private final Path root;
    private final ProjectInfo project;
    private final List<ModuleDir> modules;
    private final List<SourceDir> sourceDirs = new ArrayList<>();
    private final Map<Path, List<Marker>> buildFiles = new HashMap<>();

    SourceMarkers(Path root, ProjectInfo project) {
        this.root = root;
        this.project = project;
        this.modules = project.modules().stream()
                .map(m -> new ModuleDir(ProjectInfo.realPath(m.dir()), m.markers()))
                .sorted(deepestFirst(ModuleDir::dir))
                .toList();
        project.buildFileMarkers().forEach((file, markers) -> buildFiles.put(ProjectInfo.realPath(file), markers));

        Map<List<Path>, JavaSourceSet> byClasspath = new HashMap<>();
        for (ProjectModule module : project.modules()) {
            for (SourceSet set : module.sourceSets()) {
                Marker marker = module.markers().isEmpty() ? null : marker(set, byClasspath);
                set.generatedDirs().forEach(d -> sourceDirs.add(new SourceDir(ProjectInfo.realPath(d), true, marker)));
                Stream.concat(set.javaDirs().stream(), set.resourceDirs().stream())
                        .forEach(d -> sourceDirs.add(new SourceDir(ProjectInfo.realPath(d), false, marker)));
            }
        }
        sourceDirs.sort(deepestFirst(SourceDir::dir));
    }

    /** Reading the types of all jars takes a while, and source sets often share a classpath. */
    private static Marker marker(SourceSet set, Map<List<Path>, JavaSourceSet> byClasspath) {
        return byClasspath
                .computeIfAbsent(set.classpath(), cp -> JavaSourceSet.build(set.name(), cp))
                .withId(Tree.randomId())
                .withName(set.name());
    }

    /** The given files with their markers, without generated ones: the build would overwrite any change to those. */
    List<SourceFile> addTo(List<SourceFile> sources) {
        List<SourceFile> marked = new ArrayList<>(sources.size());
        for (SourceFile source : sources) {
            Path file = root.resolve(source.getSourcePath()).normalize();
            Optional<SourceDir> dir =
                    sourceDirs.stream().filter(d -> file.startsWith(d.dir())).findFirst();
            if (dir.isPresent() && dir.get().generated()) {
                continue;
            }
            List<Marker> added = new ArrayList<>(project.markers());
            modules.stream()
                    .filter(m -> file.startsWith(m.dir()))
                    .findFirst()
                    .ifPresent(m -> added.addAll(m.markers()));
            dir.map(SourceDir::marker).ifPresent(added::add);
            added.addAll(buildFiles.getOrDefault(file, List.of()));

            Markers markers = source.getMarkers();
            for (Marker marker : added) {
                markers = markers.addIfAbsent(marker);
            }
            marked.add(source.withMarkers(markers));
        }
        return marked;
    }

    private static <T> Comparator<T> deepestFirst(java.util.function.Function<T, Path> dir) {
        return Comparator.comparingInt((T t) -> dir.apply(t).getNameCount()).reversed();
    }
}
