package io.github.atunkodev.core.project;

import java.nio.file.Path;
import java.util.List;
import org.openrewrite.marker.Marker;

/**
 * One module of a project: a Maven module or a Gradle subproject.
 *
 * @param markers what is known about the module, such as its coordinates and Java version; added to all its files
 */
public record ProjectModule(Path dir, List<SourceSet> sourceSets, List<Marker> markers) {

    public ProjectModule {
        dir = dir.toAbsolutePath().normalize();
        sourceSets = List.copyOf(sourceSets);
        markers = List.copyOf(markers);
    }
}
