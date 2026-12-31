package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.java.marker.JavaProject;
import org.openrewrite.java.marker.JavaVersion;
import org.openrewrite.marker.Marker;
import org.openrewrite.maven.MavenExecutionContextView;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.maven.tree.ResolvedDependency;
import org.openrewrite.maven.tree.ResolvedPom;
import org.openrewrite.maven.tree.Scope;
import org.openrewrite.maven.utilities.MavenArtifactDownloader;
import org.openrewrite.xml.tree.Xml;

/**
 * Reads a Maven project from its poms, resolving dependencies with OpenRewrite's resolver. Maven itself is not run, so
 * it need not be installed and the project need not have been built.
 */
@Requirements({"atunko:CORE_MAVEN_0001", "atunko:CORE_0025.1"})
public class MavenProjectScanner implements ProjectScanner {

    private static final String COMPILER_PLUGIN = "maven-compiler-plugin";

    @Override
    @Requirements({"atunko:CORE_MAVEN_0001"})
    public ProjectInfo scan(Path projectDir) {
        Path root = ProjectInfo.realPath(projectDir);
        Path rootPom = root.resolve(MavenPoms.POM);
        if (!Files.exists(rootPom)) {
            throw new IllegalArgumentException("No pom.xml found in " + root);
        }

        List<Path> poms = MavenPoms.ofBuild(rootPom);
        ScanInputs inputs = ScanInputs.of(Stream.of(
                        MavenPoms.withParents(poms).stream(),
                        Stream.of(
                                root.resolve(".mvn/maven.config"),
                                Path.of(System.getProperty("user.home"), ".m2", "settings.xml")))
                .flatMap(s -> s)
                .toList());

        List<Throwable> problems = new ArrayList<>();
        ExecutionContext ctx = new InMemoryExecutionContext(problems::add);
        List<SourceFile> documents = MavenPoms.parse(poms, root, ctx);

        Jars jars = new Jars(ctx);
        Map<Path, SourceFile> byPath = new HashMap<>();
        documents.forEach(d -> byPath.put(d.getSourcePath(), d));
        List<ProjectModule> modules = new ArrayList<>();
        for (Path pom : poms) {
            SourceFile document = byPath.get(root.relativize(pom));
            MavenResolutionResult resolution = document == null
                    ? null
                    : document.getMarkers()
                            .findFirst(MavenResolutionResult.class)
                            .orElse(null);
            if (resolution == null) {
                throw new IllegalStateException("Cannot resolve " + pom + reason(problems));
            }
            modules.add(module(pom.getParent(), resolution, byPath, jars));
        }
        // Said rather than left to be found out; it also keeps the incomplete scan from being saved for later.
        String warning = jars.failures.isEmpty()
                ? null
                : "Some dependencies of " + root + " cannot be downloaded, their types are unknown: "
                        + jars.failures.peek().getMessage();
        return new ProjectInfo(modules, poms, Map.of(), List.of(), inputs, false, warning, projectDir);
    }

    private static String reason(List<Throwable> problems) {
        return problems.stream()
                .map(Throwable::getMessage)
                .filter(Objects::nonNull)
                .findFirst()
                .map(m -> ": " + m)
                .orElse("");
    }

    private static ProjectModule module(
            Path dir, MavenResolutionResult resolution, Map<Path, SourceFile> documents, Jars jars) {
        BuildSection build = new BuildSection(dir, resolution, documents);
        SourceSet main = new SourceSet(
                SourceSet.MAIN,
                build.dirs("sourceDirectory", "src/main/java"),
                subdirectories(dir.resolve("target/generated-sources")),
                build.resources("resources", "resource", "src/main/resources"),
                jars.of(resolution, Scope.Compile, Scope.Provided));
        SourceSet test = new SourceSet(
                SourceSet.TEST,
                build.dirs("testSourceDirectory", "src/test/java"),
                subdirectories(dir.resolve("target/generated-test-sources")),
                build.resources("testResources", "testResource", "src/test/resources"),
                jars.of(resolution, Scope.Compile, Scope.Provided, Scope.Runtime, Scope.Test));

        ResolvedPom pom = resolution.getPom();
        List<Marker> markers = new ArrayList<>();
        markers.add(new JavaProject(
                Tree.randomId(),
                pom.getArtifactId(),
                new JavaProject.Publication(pom.getGroupId(), pom.getArtifactId(), pom.getVersion())));
        javaVersion(pom).ifPresent(markers::add);
        return new ProjectModule(dir, SourceSetConvention.complete(dir, List.of(main, test)), markers);
    }

    /** The Java version the module is compiled for, when the pom or a parent of it says so. */
    private static Optional<JavaVersion> javaVersion(ResolvedPom pom) {
        String release = compilerSetting(pom, "release");
        String source = release != null ? release : compilerSetting(pom, "source");
        String target = release != null ? release : compilerSetting(pom, "target");
        if (source == null && target == null) {
            return Optional.empty();
        }
        return Optional.of(new JavaVersion(
                Tree.randomId(),
                System.getProperty("java.runtime.version"),
                System.getProperty("java.vm.vendor"),
                source != null ? source : target,
                target != null ? target : source));
    }

    private static @Nullable String compilerSetting(ResolvedPom pom, String name) {
        return Stream.of(pom.getPlugins(), pom.getPluginManagement())
                .flatMap(Collection::stream)
                .filter(p -> COMPILER_PLUGIN.equals(p.getArtifactId()))
                .map(p -> pom.getValue(p.getConfigurationStringValue(name)))
                .filter(MavenProjectScanner::isKnown)
                .findFirst()
                .orElseGet(() -> {
                    String value = pom.getValue("${maven.compiler." + name + "}");
                    return isKnown(value) ? value : null;
                });
    }

    private static boolean isKnown(@Nullable String value) {
        return value != null && !value.isBlank() && !value.contains("${");
    }

    /** Annotation processors and generators each write to a directory of their own below the given one. */
    private static List<Path> subdirectories(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.filter(Files::isDirectory).sorted().toList();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** The {@code <build>} section of a module, including what it inherits from parents within the project. */
    private record BuildSection(Path dir, MavenResolutionResult resolution, Map<Path, SourceFile> documents) {

        List<Path> dirs(String element, String convention) {
            return find(element)
                    .flatMap(Xml.Tag::getValue)
                    .map(this::resolve)
                    .map(List::of)
                    .orElseGet(() -> List.of(dir.resolve(convention)));
        }

        List<Path> resources(String container, String element, String convention) {
            return find(container)
                    .map(c -> c.getChildren(element).stream()
                            .flatMap(r -> r.getChildValue("directory").stream())
                            .map(this::resolve)
                            .distinct()
                            .toList())
                    .orElseGet(() -> List.of(dir.resolve(convention)));
        }

        private Optional<Xml.Tag> find(String element) {
            for (MavenResolutionResult pom = resolution; pom != null; pom = pom.getParent()) {
                SourceFile document = documents.get(pom.getPom().getRequested().getSourcePath());
                if (document instanceof Xml.Document xml) {
                    Optional<Xml.Tag> tag = xml.getRoot().getChild("build").flatMap(b -> b.getChild(element));
                    if (tag.isPresent()) {
                        return tag;
                    }
                }
            }
            return Optional.empty();
        }

        private Path resolve(String value) {
            String path =
                    value.strip().replace("${project.basedir}", dir.toString()).replace("${basedir}", dir.toString());
            return dir.resolve(Objects.requireNonNullElse(resolution.getPom().getValue(path), path))
                    .normalize();
        }
    }

    /** Jars of resolved dependencies. */
    private static final class Jars {

        private final MavenArtifactDownloader downloader;
        private final Queue<Throwable> failures = new ConcurrentLinkedQueue<>();

        Jars(ExecutionContext ctx) {
            MavenExecutionContextView maven = MavenExecutionContextView.view(ctx);
            Path localRepository =
                    Path.of(java.net.URI.create(maven.getLocalRepository().getUri()));
            // A jar that cannot be fetched is left out: types from it are unknown, but the project is parsed.
            this.downloader = new MavenArtifactDownloader(
                    new MavenJars(localRepository), maven.getSettings(), failures::add, ctx);
        }

        List<Path> of(MavenResolutionResult resolution, Scope... scopes) {
            return Stream.of(scopes)
                    .flatMap(s -> resolution.getDependencies().getOrDefault(s, List.of()).stream())
                    // Without a repository it is a module of this project, whose sources are parsed.
                    .filter(d -> d.getRepository() != null)
                    .distinct()
                    .toList()
                    .parallelStream()
                    .map(this::download)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }

        private @Nullable Path download(ResolvedDependency dependency) {
            return downloader.downloadArtifact(dependency);
        }
    }
}
