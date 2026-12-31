package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.gradle.tooling.GradleConnectionException;
import org.gradle.tooling.GradleConnector;
import org.gradle.tooling.ProjectConnection;
import org.gradle.tooling.model.DomainObjectSet;
import org.gradle.tooling.model.GradleProject;
import org.gradle.tooling.model.build.BuildEnvironment;
import org.gradle.tooling.model.idea.IdeaContentRoot;
import org.gradle.tooling.model.idea.IdeaDependency;
import org.gradle.tooling.model.idea.IdeaJavaLanguageSettings;
import org.gradle.tooling.model.idea.IdeaModule;
import org.gradle.tooling.model.idea.IdeaProject;
import org.gradle.tooling.model.idea.IdeaSingleEntryLibraryDependency;
import org.gradle.tooling.model.idea.IdeaSourceDirectory;
import org.jspecify.annotations.Nullable;
import org.openrewrite.Tree;
import org.openrewrite.gradle.toolingapi.OpenRewriteModel;
import org.openrewrite.gradle.toolingapi.OpenRewriteModelProxy;
import org.openrewrite.java.marker.JavaProject;
import org.openrewrite.java.marker.JavaVersion;
import org.openrewrite.marker.BuildTool;
import org.openrewrite.marker.Marker;

/**
 * Reads a Gradle project through the Gradle Tooling API: source directories and classpaths from Gradle's IDE model,
 * dependencies as declared in build files from OpenRewrite's own model.
 */
@Requirements({"atunko:CORE_GRADLE_0001", "atunko:CORE_0025.2"})
public class GradleProjectScanner implements ProjectScanner {

    /** System property naming the Maven repository that OpenRewrite's Gradle plugin is taken from. */
    public static final String MODEL_REPOSITORY_PROPERTY = "atunko.gradle.model-repository";

    private static final List<String> SETTINGS_FILES = List.of("settings.gradle", "settings.gradle.kts");
    private static final List<String> BUILD_FILES = List.of("build.gradle", "build.gradle.kts");
    private static final String PROPERTIES = "gradle.properties";
    private static final List<String> WRAPPER_FILES = List.of(
            "gradle/wrapper/gradle-wrapper.properties", "gradle/wrapper/gradle-wrapper.jar", "gradlew", "gradlew.bat");

    private final String modelRepository;

    public GradleProjectScanner() {
        this(System.getProperty(MODEL_REPOSITORY_PROPERTY, "https://repo.maven.apache.org/maven2"));
    }

    GradleProjectScanner(String modelRepository) {
        this.modelRepository = modelRepository;
    }

    /** Whether the directory is the root of a Gradle build. */
    static boolean isGradleProject(Path dir) {
        return Stream.concat(SETTINGS_FILES.stream(), BUILD_FILES.stream())
                .anyMatch(f -> Files.isRegularFile(dir.resolve(f)));
    }

    @Override
    @Requirements({"atunko:CORE_GRADLE_0001"})
    public ProjectInfo scan(Path projectDir) {
        Path root = ProjectInfo.realPath(projectDir);
        if (!Files.isDirectory(root)) {
            throw new IllegalArgumentException("Directory does not exist: " + root);
        }
        if (!isGradleProject(root)) {
            throw new IllegalArgumentException("No Gradle build files found in " + root);
        }

        ScanInputs inputs = ScanInputs.of(scanInputs(root));
        try (ProjectConnection connection = GradleConnector.newConnector()
                .forProjectDirectory(root.toFile())
                .connect()) {
            IdeaProject ideaProject = connection.model(IdeaProject.class).get();
            OpenRewriteModel model = null;
            String warning = null;
            try {
                model = openRewriteModel(connection);
            } catch (GradleConnectionException e) {
                warning = "Recipes for Gradle build files are not available: " + rootCause(e);
            }
            String gradleVersion =
                    connection.getModel(BuildEnvironment.class).getGradle().getGradleVersion();
            return projectInfo(root, ideaProject, model, gradleVersion, inputs, warning);
        }
    }

    private static ProjectInfo projectInfo(
            Path root,
            IdeaProject project,
            @Nullable OpenRewriteModel model,
            String gradleVersion,
            ScanInputs inputs,
            @Nullable String warning) {
        List<ProjectModule> modules = new ArrayList<>();
        Set<Path> buildFiles = new LinkedHashSet<>();
        Map<Path, List<Marker>> buildModels = new HashMap<>();

        SETTINGS_FILES.stream().map(root::resolve).filter(Files::isRegularFile).forEach(settings -> {
            buildFiles.add(settings);
            if (model != null && model.getGradleSettings() != null) {
                buildModels.put(settings, List.of(model.getGradleSettings()));
            }
        });
        for (IdeaModule module : project.getModules()) {
            GradleProject gradleProject = module.getGradleProject();
            Path dir = ProjectInfo.realPath(gradleProject.getProjectDirectory().toPath());
            var declared =
                    model == null ? null : model.getGradleProjectsByPath().get(gradleProject.getPath());
            modules.add(module(dir, module, project.getJavaLanguageSettings(), declared));

            File script = gradleProject.getBuildScript().getSourceFile();
            if (script != null && script.isFile()) {
                Path buildFile = ProjectInfo.realPath(script.toPath());
                buildFiles.add(buildFile);
                if (declared != null) {
                    buildModels.put(buildFile, List.of(declared));
                }
            }
            addIfPresent(dir.resolve(PROPERTIES), buildFiles);
        }
        addIfPresent(root.resolve(PROPERTIES), buildFiles);
        buildFiles.addAll(versionCatalogs(root));
        WRAPPER_FILES.forEach(f -> addIfPresent(root.resolve(f), buildFiles));

        return new ProjectInfo(
                modules,
                List.copyOf(buildFiles),
                buildModels,
                List.of(new BuildTool(Tree.randomId(), BuildTool.Type.Gradle, gradleVersion)),
                inputs,
                false,
                warning,
                root);
    }

    /**
     * What OpenRewrite's Gradle recipes need to know about the build.
     *
     * @throws GradleConnectionException when it cannot be determined, for example because the plugin that collects it
     *     cannot be downloaded
     */
    @Requirements({"atunko:CORE_0025.2"})
    private OpenRewriteModel openRewriteModel(ProjectConnection connection) {
        try {
            // Outside the project: OpenRewrite's own model builder would write this file into it.
            Path initScript = Files.createTempFile("atunko-openrewrite-model", ".gradle");
            try {
                Files.writeString(initScript, initScript(modelRepository, openRewriteVersion()));
                return OpenRewriteModel.from(connection
                        .model(OpenRewriteModelProxy.class)
                        .withArguments("--init-script", initScript.toString())
                        .get());
            } finally {
                Files.deleteIfExists(initScript);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }

    /** Recorded at build time: a shadow JAR has lost the manifests of the libraries in it. */
    private static String openRewriteVersion() throws IOException {
        Properties properties = new Properties();
        try (InputStream in =
                GradleProjectScanner.class.getResourceAsStream("/io/github/atunkodev/core/openrewrite.properties")) {
            properties.load(in);
        }
        return properties.getProperty("version");
    }

    private static String initScript(String repository, String version) {
        return """
            initscript {
                repositories { maven { url = uri('%s') } }
                dependencies { classpath 'org.openrewrite.gradle.tooling:plugin:%s' }
            }
            allprojects { apply plugin: org.openrewrite.gradle.toolingapi.ToolingApiOpenRewriteModelPlugin }
            """.formatted(repository, version);
    }

    private static ProjectModule module(
            Path dir,
            IdeaModule module,
            @Nullable IdeaJavaLanguageSettings projectSettings,
            org.openrewrite.gradle.marker.@Nullable GradleProject declared) {
        List<Path> compile = classpath(module, Set.of("COMPILE", "PROVIDED"));
        List<Path> all = classpath(module, Set.of("COMPILE", "PROVIDED", "RUNTIME", "TEST"));
        List<SourceSet> sourceSets = List.of(
                sourceSet(
                        SourceSet.MAIN,
                        module,
                        IdeaContentRoot::getSourceDirectories,
                        IdeaContentRoot::getResourceDirectories,
                        compile),
                sourceSet(
                        SourceSet.TEST,
                        module,
                        IdeaContentRoot::getTestDirectories,
                        IdeaContentRoot::getTestResourceDirectories,
                        all));

        List<Marker> markers = new ArrayList<>();
        markers.add(new JavaProject(
                Tree.randomId(),
                module.getGradleProject().getName(),
                declared == null
                        ? null
                        : new JavaProject.Publication(declared.getGroup(), declared.getName(), declared.getVersion())));
        javaVersion(module, projectSettings).ifPresent(markers::add);
        return new ProjectModule(dir, SourceSetConvention.complete(dir, sourceSets), markers);
    }

    private static List<Path> classpath(IdeaModule module, Set<String> scopes) {
        List<Path> classpath = new ArrayList<>();
        for (IdeaDependency dependency : module.getDependencies()) {
            if (dependency instanceof IdeaSingleEntryLibraryDependency library
                    && scopes.contains(library.getScope().getScope())) {
                classpath.add(library.getFile().toPath());
            }
        }
        return classpath.stream().distinct().toList();
    }

    private static SourceSet sourceSet(
            String name,
            IdeaModule module,
            Function<IdeaContentRoot, DomainObjectSet<? extends IdeaSourceDirectory>> java,
            Function<IdeaContentRoot, DomainObjectSet<? extends IdeaSourceDirectory>> resources,
            List<Path> classpath) {
        File buildDir = module.getGradleProject().getBuildDirectory();
        Path output = buildDir == null ? null : buildDir.toPath();
        List<Path> javaDirs = new ArrayList<>();
        List<Path> generatedDirs = new ArrayList<>();
        List<Path> resourceDirs = new ArrayList<>();
        for (IdeaContentRoot root : module.getContentRoots()) {
            for (IdeaSourceDirectory dir : java.apply(root)) {
                Path path = dir.getDirectory().toPath();
                (isGenerated(path, output) ? generatedDirs : javaDirs).add(path);
            }
            for (IdeaSourceDirectory dir : resources.apply(root)) {
                Path path = dir.getDirectory().toPath();
                if (!isGenerated(path, output)) {
                    resourceDirs.add(path);
                }
            }
        }
        return new SourceSet(name, javaDirs, generatedDirs, resourceDirs, classpath);
    }

    private static boolean isGenerated(Path dir, @Nullable Path output) {
        return output != null && dir.startsWith(output);
    }

    private static Optional<JavaVersion> javaVersion(
            IdeaModule module, @Nullable IdeaJavaLanguageSettings projectSettings) {
        IdeaJavaLanguageSettings own = module.getJavaLanguageSettings();
        IdeaJavaLanguageSettings settings = own != null ? own : projectSettings;
        var source = firstKnown(own, projectSettings, IdeaJavaLanguageSettings::getLanguageLevel);
        if (settings == null || source == null) {
            return Optional.empty();
        }
        var target = firstKnown(own, projectSettings, IdeaJavaLanguageSettings::getTargetBytecodeVersion);
        return Optional.of(new JavaVersion(
                Tree.randomId(),
                System.getProperty("java.runtime.version"),
                System.getProperty("java.vm.vendor"),
                source.getMajorVersion(),
                target != null ? target.getMajorVersion() : source.getMajorVersion()));
    }

    private static <T> @Nullable T firstKnown(
            @Nullable IdeaJavaLanguageSettings own,
            @Nullable IdeaJavaLanguageSettings project,
            Function<IdeaJavaLanguageSettings, @Nullable T> value) {
        return Stream.of(Optional.ofNullable(own), Optional.ofNullable(project))
                .flatMap(Optional::stream)
                .map(s -> Optional.ofNullable(value.apply(s)))
                .flatMap(Optional::stream)
                .findFirst()
                .orElse(null);
    }

    /** Every file that can influence the build: scripts, properties and catalogs anywhere, and all of buildSrc. */
    @Requirements({"atunko:CORE_0025.4"})
    private static List<Path> scanInputs(Path root) {
        List<Path> inputs = new ArrayList<>();
        Stream.of(SETTINGS_FILES, BUILD_FILES, List.of(PROPERTIES, WRAPPER_FILES.getFirst()))
                .flatMap(List::stream)
                .map(root::resolve)
                .forEach(inputs::add);
        Path buildSrc = root.resolve("buildSrc");
        for (Path file : ProjectInfo.ofDirectory(root, null).files()) {
            String name = file.getFileName().toString();
            if (name.endsWith(".gradle")
                    || name.endsWith(".gradle.kts")
                    || name.endsWith(".versions.toml")
                    || name.equals(PROPERTIES)
                    || file.startsWith(buildSrc)) {
                inputs.add(file);
            }
        }
        return inputs;
    }

    private static List<Path> versionCatalogs(Path root) {
        Path dir = root.resolve("gradle");
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().endsWith(".versions.toml"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void addIfPresent(Path file, Set<Path> files) {
        if (Files.isRegularFile(file)) {
            files.add(file);
        }
    }
}
