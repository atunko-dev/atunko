package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.openrewrite.marker.Marker;

/**
 * Everything {@link ProjectSourceParser} needs to parse a project.
 *
 * @param modules the project's modules
 * @param buildFiles build files that live outside the source/resource directories, for example the {@code pom.xml} of
 *     each Maven module; parsed with the build system's parser so build recipes can act
 * @param buildFileMarkers build models by absolute build file, added to the parsed file
 * @param markers what is known about the project as a whole; added to all files
 * @param scanInputs the files this description was derived from
 * @param wholeDirectory whether the modules' directories are whole directory trees rather than source directories, so
 *     that build output and tool directories in them have to be skipped
 * @param warning why less is known about the project than its build should tell, or {@code null}
 * @param rootDir directory of a scanned build, whose configuration files outside the source sets are parsed too;
 *     {@code null} when the modules' directories already hold everything there is to parse
 */
public record ProjectInfo(
        List<ProjectModule> modules,
        List<Path> buildFiles,
        Map<Path, List<Marker>> buildFileMarkers,
        List<Marker> markers,
        ScanInputs scanInputs,
        boolean wholeDirectory,
        @Nullable String warning,
        @Nullable Path rootDir) {

    private static final Set<String> OUTPUT_DIRS = Set.of("target", "build", "out", "bin");

    /** Configuration formats that are parsed wherever they are; code outside a source set has no classpath. */
    private static final Set<String> CONFIGURATION_EXTENSIONS =
            Set.of("yml", "yaml", "json", "xml", "properties", "toml");

    /** Hidden directories that hold configuration of the project rather than of a tool on this machine. */
    private static final Set<String> CONFIGURATION_DIRS = Set.of(".github", ".mvn");

    private static final List<String> PROJECT_MARKS =
            List.of("pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", ".git");

    /** As large a configuration file as is still worth holding in memory; generated data is often larger. */
    private static final long MAX_CONFIGURATION_BYTES = 10L * 1024 * 1024;

    public ProjectInfo {
        modules = List.copyOf(modules);
        buildFiles = List.copyOf(buildFiles);
        buildFileMarkers = Map.copyOf(buildFileMarkers);
        markers = List.copyOf(markers);
    }

    public ProjectInfo(List<Path> classpath, List<Path> sourceDirs) {
        this(classpath, sourceDirs, List.of(), List.of(), List.of(), List.of());
    }

    public ProjectInfo(
            List<Path> classpath,
            List<Path> sourceDirs,
            List<Path> resourceDirs,
            List<Path> testSourceDirs,
            List<Path> testResourceDirs) {
        this(classpath, sourceDirs, resourceDirs, testSourceDirs, testResourceDirs, List.of());
    }

    /** A project of one module about which nothing but its files is known. */
    public ProjectInfo(
            List<Path> classpath,
            List<Path> sourceDirs,
            List<Path> resourceDirs,
            List<Path> testSourceDirs,
            List<Path> testResourceDirs,
            List<Path> buildFiles) {
        this(
                List.of(new ProjectModule(
                        Path.of("."),
                        List.of(
                                new SourceSet(SourceSet.MAIN, sourceDirs, List.of(), resourceDirs, classpath),
                                new SourceSet(SourceSet.TEST, testSourceDirs, List.of(), testResourceDirs, classpath)),
                        List.of())),
                buildFiles,
                Map.of(),
                List.of(),
                ScanInputs.NONE,
                false,
                null,
                null);
    }

    /** A directory without a usable build: every supported file in it, and no dependency information. */
    public static ProjectInfo ofDirectory(Path dir, @Nullable String warning) {
        Path root = dir.toAbsolutePath().normalize();
        SourceSet everything = new SourceSet(SourceSet.MAIN, List.of(root), List.of(), List.of(), List.of());
        return new ProjectInfo(
                List.of(new ProjectModule(root, List.of(everything), List.of())),
                List.of(),
                Map.of(),
                List.of(),
                ScanInputs.NONE,
                true,
                warning,
                null);
    }

    /** Libraries of all modules; one list, because all Java sources are parsed together. */
    public List<Path> classpath() {
        return sourceSets().flatMap(s -> s.classpath().stream()).distinct().toList();
    }

    public List<Path> sourceDirs() {
        return dirs(false, SourceSet::javaDirs);
    }

    public List<Path> resourceDirs() {
        return dirs(false, SourceSet::resourceDirs);
    }

    public List<Path> testSourceDirs() {
        return dirs(true, SourceSet::javaDirs);
    }

    public List<Path> testResourceDirs() {
        return dirs(true, SourceSet::resourceDirs);
    }

    public List<Path> allSourceAndResourceDirs() {
        return sourceSets()
                .flatMap(s -> Stream.of(s.javaDirs(), s.resourceDirs(), s.generatedDirs()))
                .flatMap(List::stream)
                .distinct()
                .toList();
    }

    /**
     * Every file below the project's source and resource directories, and the configuration files elsewhere in a
     * scanned build. Both the parser and {@link ParsedSourcesCache} must derive their file
     * sets from this single method so the fingerprinted files can never drift from the parsed ones.
     */
    @Requirements({"atunko:CORE_0025.5"})
    public List<Path> files() {
        Set<Path> files = new LinkedHashSet<>();
        for (Path dir : allSourceAndResourceDirs()) {
            files.addAll(filesBelow(realPath(dir)));
        }
        if (rootDir != null) {
            files.addAll(projectFiles(realPath(rootDir), CONFIGURATION_EXTENSIONS, MAX_CONFIGURATION_BYTES));
        }
        return List.copyOf(files);
    }

    /**
     * What a run cannot do with the project's sources: files of another language that are left out, and Kotlin that
     * cannot be linked to the Java sources. Sources are looked for in the whole project, because a build does not
     * necessarily list the source directories of other languages.
     *
     * @param projectDir root of the project
     */
    @Requirements({"atunko:CORE_0030", "atunko:CORE_0031.2"})
    public List<String> sourceWarnings(Path projectDir) {
        List<Path> parsed = files();
        Set<Path> all = new LinkedHashSet<>(parsed);
        if (!wholeDirectory) {
            all.addAll(projectFiles(realPath(projectDir), Set.of("kt", "groovy"), Long.MAX_VALUE));
        }
        List<String> warnings = new ArrayList<>();
        long groovy = all.stream().filter(f -> "groovy".equals(extension(f))).count();
        if (groovy > 0) {
            warnings.add("Skipped " + groovy + " Groovy source file(s): atunko does not parse Groovy, so nothing in"
                    + " them is changed. Check that they still compile.");
        }
        Set<Path> read = new HashSet<>(parsed);
        long kotlin = all.stream()
                .filter(f -> "kt".equals(extension(f)) && !read.contains(f))
                .count();
        if (kotlin > 0) {
            warnings.add("Skipped " + kotlin + " Kotlin source file(s) outside the source directories. Check that"
                    + " they still compile.");
        }
        boolean mixed = parsed.stream().anyMatch(f -> "kt".equals(extension(f)))
                && parsed.stream().anyMatch(f -> "java".equals(extension(f)));
        if (mixed && compiledDirs().stream().noneMatch(ProjectInfo::hasClassFiles)) {
            warnings.add("No compiled classes found: build the project first, or references between Java and Kotlin"
                    + " are not changed.");
        }
        return warnings;
    }

    /**
     * The class directories of the project's own build, for projects with Kotlin sources and none otherwise. The
     * Java and Kotlin parsers each learn the types of the other language from them.
     */
    @Requirements({"atunko:CORE_0031.1"})
    List<Path> compiledDirs() {
        if (files().stream().noneMatch(f -> "kt".equals(extension(f)))) {
            return List.of();
        }
        return modules.stream()
                .map(m -> realPath(m.dir()))
                .flatMap(dir -> Stream.concat(
                        Stream.of(dir.resolve("target/classes"), dir.resolve("target/test-classes")),
                        Stream.of("java", "kotlin")
                                .flatMap(language -> subdirectories(dir.resolve("build/classes/" + language)))))
                .filter(Files::isDirectory)
                .distinct()
                .toList();
    }

    private static boolean hasClassFiles(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.anyMatch(f -> "class".equals(extension(f)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Stream<Path> subdirectories(Path dir) {
        if (!Files.isDirectory(dir)) {
            return Stream.of();
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.sorted().toList().stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Whether a module has a Kotlin source directory that this description does not list, because it was created
     * after the scan. Adding one changes no build file.
     */
    boolean lacksKotlinDir() {
        if (wholeDirectory) {
            return false;
        }
        Set<Path> listed =
                allSourceAndResourceDirs().stream().map(ProjectInfo::realPath).collect(Collectors.toSet());
        return modules.stream()
                .flatMap(m -> subdirectories(realPath(m.dir()).resolve("src")))
                .map(set -> set.resolve("kotlin"))
                .anyMatch(dir -> Files.isDirectory(dir) && !listed.contains(realPath(dir)));
    }

    private static String extension(Path file) {
        String name = file.getFileName().toString();
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private List<Path> filesBelow(Path root) {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        List<Path> files = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    return wholeDirectory && !dir.equals(root) && isSkipped(root.relativize(dir))
                            ? FileVisitResult.SKIP_SUBTREE
                            : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (Files.isRegularFile(file)) {
                        files.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files.stream().sorted().toList();
    }

    /** Files of the project with one of the extensions, outside build output and other projects. */
    private List<Path> projectFiles(Path root, Set<String> extensions, long maxBytes) {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        Set<Path> moduleDirs = modules.stream().map(m -> realPath(m.dir())).collect(Collectors.toSet());
        List<Path> files = new ArrayList<>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    boolean skip = !dir.equals(root)
                            && (isOtherProject(dir, moduleDirs)
                                    || (!CONFIGURATION_DIRS.contains(
                                                    dir.getFileName().toString())
                                            && isSkipped(root.relativize(dir))));
                    return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    // Not a link: it may lead out of the project, and a recipe would write through it.
                    if (attrs.isRegularFile()
                            && attrs.size() <= maxBytes
                            && extensions.contains(extension(file))
                            && Files.isReadable(file)) {
                        files.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException {
                    // Outside the source sets, something we may not read is left alone, not a reason to stop.
                    if (e instanceof AccessDeniedException) {
                        return FileVisitResult.CONTINUE;
                    }
                    throw e;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files.stream().sorted().toList();
    }

    /** A build or repository of its own inside the project, which a run on this project must leave alone. */
    private static boolean isOtherProject(Path dir, Set<Path> moduleDirs) {
        return !moduleDirs.contains(dir) && PROJECT_MARKS.stream().anyMatch(mark -> Files.exists(dir.resolve(mark)));
    }

    /** A directory named like build output is only skipped outside {@code src}, where it could be a package. */
    private static boolean isSkipped(Path relative) {
        String name = relative.getFileName().toString();
        if (name.startsWith(".") || "node_modules".equals(name)) {
            return true;
        }
        if (!OUTPUT_DIRS.contains(name)) {
            return false;
        }
        for (Path segment : relative) {
            if ("src".equals(segment.toString())) {
                return false;
            }
        }
        return true;
    }

    /** The path without symbolic links, or the plain absolute path when there is nothing there. */
    static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            // Declared but absent, like a source set without files: nothing to resolve, nothing to parse.
            return path.toAbsolutePath().normalize();
        }
    }

    private Stream<SourceSet> sourceSets() {
        return modules.stream().flatMap(m -> m.sourceSets().stream());
    }

    private List<Path> dirs(boolean test, Function<SourceSet, List<Path>> kind) {
        return sourceSets()
                .filter(s -> test != SourceSet.MAIN.equals(s.name()))
                .flatMap(s -> kind.apply(s).stream())
                .distinct()
                .toList();
    }
}
