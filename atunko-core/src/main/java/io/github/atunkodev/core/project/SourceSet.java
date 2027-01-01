package io.github.atunkodev.core.project;

import java.nio.file.Path;
import java.util.List;

/**
 * Sources that are compiled together, such as {@code main} or {@code test}.
 *
 * @param javaDirs directories with Java and Kotlin sources
 * @param generatedDirs directories with generated Java sources; parsed so that their types are known, but never changed
 * @param resourceDirs directories with resources
 * @param classpath library jars the sources are compiled against; sources of other modules are not listed
 */
public record SourceSet(
        String name, List<Path> javaDirs, List<Path> generatedDirs, List<Path> resourceDirs, List<Path> classpath) {

    public static final String MAIN = "main";
    public static final String TEST = "test";

    public SourceSet {
        javaDirs = List.copyOf(javaDirs);
        generatedDirs = List.copyOf(generatedDirs);
        resourceDirs = List.copyOf(resourceDirs);
        classpath = List.copyOf(classpath);
    }
}
