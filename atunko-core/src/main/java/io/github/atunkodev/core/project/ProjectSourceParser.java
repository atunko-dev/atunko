package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Parser;
import org.openrewrite.SourceFile;
import org.openrewrite.gradle.GradleParser;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.java.JavaParser;
import org.openrewrite.json.JsonParser;
import org.openrewrite.kotlin.KotlinParser;
import org.openrewrite.marker.Marker;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.properties.PropertiesParser;
import org.openrewrite.quark.QuarkParser;
import org.openrewrite.text.PlainTextParser;
import org.openrewrite.toml.TomlParser;
import org.openrewrite.tree.ParseError;
import org.openrewrite.xml.XmlParser;
import org.openrewrite.yaml.YamlParser;

public class ProjectSourceParser {

    /** Build files with this exact name are parsed by {@code MavenParser}, not {@link XmlParser}. */
    private static final String POM_FILE_NAME = "pom.xml";

    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);

    private static final Set<String> JAVA_EXTENSIONS = Set.of("java");
    private static final Set<String> KOTLIN_EXTENSIONS = Set.of("kt");
    private static final Set<String> XML_EXTENSIONS = Set.of("xml", "xsd", "xsl", "xslt", "wsdl", "tld");
    private static final Set<String> YAML_EXTENSIONS = Set.of("yml", "yaml");
    private static final Set<String> JSON_EXTENSIONS = Set.of("json");
    private static final Set<String> PROPERTIES_EXTENSIONS = Set.of("properties");
    private static final Set<String> TOML_EXTENSIONS = Set.of("toml");

    private final @Nullable LstStore store;

    /** A parser that keeps its results on disk, unless the cache is disabled. */
    public ProjectSourceParser() {
        this(Boolean.getBoolean(ParsedSourcesCache.DISABLE_PROPERTY) ? null : LstStore.inCacheDir());
    }

    private ProjectSourceParser(@Nullable LstStore store) {
        this.store = store;
    }

    /** A parser that parses every time, and reads and writes nothing but the project. */
    public static ProjectSourceParser uncached() {
        return new ProjectSourceParser((LstStore) null);
    }

    @Requirements({"atunko:CORE_0003", "atunko:CORE_0003.1"})
    public List<SourceFile> parse(Path projectDir, ProjectInfo projectInfo) {
        return parseWithCapabilities(projectDir, projectInfo).sources();
    }

    /**
     * Parses the project and additionally reports which {@link SourceCapability} the parsed source set provides.
     *
     * <p>A capability is reported only when the corresponding parser actually produced at least one source file.
     * {@link SourceCapability#MAVEN} and {@link SourceCapability#GRADLE} additionally need the build model that the
     * recipes of these build tools work on: a build file alone is not enough.
     *
     * @param projectDir directory every source path is made relative to, which is also where changes are applied; a
     *     source directory outside it yields {@code ../} paths
     */
    @Requirements({
        "atunko:CORE_0003",
        "atunko:CORE_0003.1",
        "atunko:CORE_0015.1",
        "atunko:CORE_0016",
        "atunko:CORE_0024.1",
        "atunko:CORE_0025"
    })
    public ParsedSources parseWithCapabilities(Path projectDir, ProjectInfo projectInfo) {
        // Real paths on both sides: a build tool may report canonical paths for a project opened through a symlink.
        Path root = ProjectInfo.realPath(projectDir);
        ParsedSources parsed = savedOrParsed(root, projectInfo);

        // Markers are never saved: they describe the build and the checkout, which change without any file parsed.
        List<SourceFile> marked = new SourceMarkers(root, projectInfo).addTo(parsed.sources());
        Set<SourceCapability> capabilities = EnumSet.noneOf(SourceCapability.class);
        capabilities.addAll(parsed.capabilities());
        if (anyMarked(marked, GradleProject.class)) {
            capabilities.add(SourceCapability.GRADLE);
        }
        return new ParsedSources(marked, capabilities);
    }

    @Requirements({"atunko:CORE_0028", "atunko:CORE_0028.3"})
    private ParsedSources savedOrParsed(Path root, ProjectInfo projectInfo) {
        if (store == null) {
            return parseFiles(root, projectInfo).sources();
        }
        String before = store.stamp(projectInfo);
        Optional<String> key = store.key(root, projectInfo);
        Optional<ParsedSources> saved = key.flatMap(k -> store.load(root, k));
        if (saved.isPresent()) {
            return saved.get();
        }
        Parsed result = parseFiles(root, projectInfo);
        ParsedSources parsed = result.sources();
        // A pom that did not resolve may do so next time, without any file having changed.
        // A file edited meanwhile may have been parsed with other content than the key was made from.
        if (key.isPresent() && result.pomsResolved() && before.equals(store.stamp(projectInfo))) {
            store.save(root, key.get(), parsed);
        }
        return parsed;
    }

    /** @param pomsResolved whether every pom of the build got its Maven model */
    private record Parsed(ParsedSources sources, boolean pomsResolved) {}

    private static Parsed parseFiles(Path root, ProjectInfo projectInfo) {
        FilesByParser files = FilesByParser.of(projectInfo);
        Set<SourceCapability> capabilities = EnumSet.noneOf(SourceCapability.class);
        List<SourceFile> sources = new ArrayList<>();
        ExecutionContext ctx = new InMemoryExecutionContext();

        List<Path> classpath = Stream.concat(projectInfo.classpath().stream(), projectInfo.compiledDirs().stream())
                .toList();
        List<SourceFile> java = parseJavaFiles(files.with(JAVA_EXTENSIONS), classpath, root, ctx);
        add(java, SourceCapability.JAVA, sources, capabilities);
        // Java recipes act on Kotlin too.
        add(
                parseKotlinFiles(files.with(KOTLIN_EXTENSIONS), classpath, root, ctx),
                SourceCapability.JAVA,
                sources,
                capabilities);

        List<SourceFile> poms = parsePomFiles(files.poms(), root, ctx);
        add(poms, SourceCapability.XML, sources, capabilities);
        if (anyMarked(poms, MavenResolutionResult.class)) {
            capabilities.add(SourceCapability.MAVEN);
        }

        add(parse(GradleParser.builder(), files.gradle(), root, ctx), null, sources, capabilities);
        add(
                parse(XmlParser.builder(), files.with(XML_EXTENSIONS), root, ctx),
                SourceCapability.XML,
                sources,
                capabilities);
        add(
                parse(YamlParser.builder(), files.with(YAML_EXTENSIONS), root, ctx),
                SourceCapability.YAML,
                sources,
                capabilities);
        add(
                parse(JsonParser.builder(), files.with(JSON_EXTENSIONS), root, ctx),
                SourceCapability.JSON,
                sources,
                capabilities);
        add(
                parse(PropertiesParser.builder(), files.with(PROPERTIES_EXTENSIONS), root, ctx),
                SourceCapability.PROPERTIES,
                sources,
                capabilities);
        add(parse(TomlParser.builder(), files.with(TOML_EXTENSIONS), root, ctx), null, sources, capabilities);
        add(parse(PlainTextParser.builder(), files.scripts(), root, ctx), null, sources, capabilities);
        add(parse(QuarkParser.builder(), files.binaries(), root, ctx), null, sources, capabilities);

        boolean pomsResolved = poms.stream()
                        .filter(p -> p.getMarkers()
                                .findFirst(MavenResolutionResult.class)
                                .isPresent())
                        .count()
                == files.poms().size();
        return new Parsed(new ParsedSources(sources, capabilities), pomsResolved);
    }

    private static void add(
            List<SourceFile> parsed,
            @Nullable SourceCapability capability,
            List<SourceFile> sources,
            Set<SourceCapability> capabilities) {
        sources.addAll(parsed);
        if (capability != null && !parsed.isEmpty()) {
            capabilities.add(capability);
        }
    }

    private static boolean anyMarked(List<SourceFile> sources, Class<? extends Marker> marker) {
        return sources.stream()
                .anyMatch(s -> !(s instanceof ParseError)
                        && s.getMarkers().findFirst(marker).isPresent());
    }

    /** The project's files, each assigned to the one parser that reads it. */
    private record FilesByParser(
            Map<String, List<Path>> byExtension,
            List<Path> poms,
            List<Path> gradle,
            List<Path> scripts,
            List<Path> binaries) {

        /**
         * A pom or Gradle script counts as a build file only when it is declared as one: the same file among the
         * resources, such as a template or test fixture, is data of the project and not part of its build.
         */
        @Requirements({"atunko:CORE_0016.1", "atunko:CORE_0025.2"})
        static FilesByParser of(ProjectInfo projectInfo) {
            Set<Path> declared = new LinkedHashSet<>();
            for (Path buildFile : projectInfo.buildFiles()) {
                if (Files.isRegularFile(buildFile)) {
                    declared.add(ProjectInfo.realPath(buildFile));
                }
            }
            Set<Path> all = new LinkedHashSet<>(projectInfo.files());
            all.addAll(declared);

            FilesByParser result = new FilesByParser(
                    new HashMap<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
            for (Path file : all) {
                String name = file.getFileName().toString();
                boolean build = projectInfo.wholeDirectory() || declared.contains(file);
                if (build && POM_FILE_NAME.equals(name)) {
                    result.poms.add(file);
                } else if (build && (name.endsWith(".gradle") || name.endsWith(".gradle.kts"))) {
                    result.gradle.add(file);
                } else if (declared.contains(file) && name.endsWith(".jar")) {
                    result.binaries.add(file);
                } else if (declared.contains(file) && name.startsWith("gradlew")) {
                    result.scripts.add(file);
                } else {
                    result.byExtension
                            .computeIfAbsent(extension(file), k -> new ArrayList<>())
                            .add(file);
                }
            }
            return result;
        }

        List<Path> with(Set<String> extensions) {
            return extensions.stream()
                    .flatMap(e -> byExtension.getOrDefault(e, List.of()).stream())
                    .sorted()
                    .toList();
        }
    }

    /**
     * Parses all Java files together, so that types resolve across modules that were never compiled. The compiler
     * accepts a class only once, though, while modules may well have classes of the same name. Each further one is
     * parsed in another round, again together with everything else.
     */
    @Requirements({"atunko:CORE_0025"})
    private static List<SourceFile> parseJavaFiles(
            List<Path> files, List<Path> classpath, Path root, ExecutionContext ctx) {
        Map<String, List<Path>> byClass = new LinkedHashMap<>();
        for (Path file : files) {
            byClass.computeIfAbsent(className(file), k -> new ArrayList<>()).add(file);
        }
        int rounds = byClass.values().stream().mapToInt(List::size).max().orElse(0);
        List<SourceFile> parsed = new ArrayList<>();
        for (int i = 0; i < rounds; i++) {
            int round = i;
            Set<Path> wanted = new HashSet<>();
            List<Path> together = new ArrayList<>();
            for (List<Path> sameClass : byClass.values()) {
                together.add(sameClass.get(Math.min(round, sameClass.size() - 1)));
                if (round < sameClass.size()) {
                    wanted.add(root.relativize(sameClass.get(round)));
                }
            }
            parseTogether(together, classpath, root, ctx).stream()
                    .filter(s -> wanted.contains(s.getSourcePath()))
                    .forEach(parsed::add);
        }
        return parsed;
    }

    @Requirements({"atunko:CORE_0031"})
    private static List<SourceFile> parseKotlinFiles(
            List<Path> files, List<Path> classpath, Path root, ExecutionContext ctx) {
        KotlinParser.Builder builder = KotlinParser.builder();
        if (!classpath.isEmpty()) {
            builder.classpath(classpath);
        }
        return parse(builder, files, root, ctx);
    }

    private static String className(Path file) {
        try {
            // Package names are found in any encoding, and this decoding never fails.
            Matcher declaration = PACKAGE.matcher(Files.readString(file, StandardCharsets.ISO_8859_1));
            return (declaration.find() ? declaration.group(1) : "") + "." + file.getFileName();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<SourceFile> parseTogether(
            List<Path> files, List<Path> classpath, Path root, ExecutionContext ctx) {
        JavaParser.Builder<?, ?> builder = JavaParser.fromJavaVersion();
        if (!classpath.isEmpty()) {
            builder.classpath(classpath);
        }
        return parse(builder, files, root, ctx);
    }

    /**
     * Parses every {@code pom.xml} of the project in a single {@link org.openrewrite.maven.MavenParser} call so that
     * parent/child relationships within a multi-module build resolve against each other rather than against a
     * repository.
     *
     * <p>A pom only counts as Maven-parsed when the resulting document carries a {@link MavenResolutionResult}
     * marker — that marker is what every {@code org.openrewrite.maven.*} recipe requires. Poms that failed to resolve
     * (unresolvable parent, missing dependency, offline run) are re-parsed with {@link XmlParser} so that they are
     * still present as plain XML and carry no parse-failure markers.
     */
    @Requirements({"atunko:CORE_0016", "atunko:CORE_0016.1", "atunko:CORE_0016.2"})
    private static List<SourceFile> parsePomFiles(List<Path> pomFiles, Path root, ExecutionContext ctx) {
        if (pomFiles.isEmpty()) {
            return List.of();
        }
        List<SourceFile> mavenParsed;
        try {
            // Swallow resolution errors: a failed pom is handled by falling back to XML, not by failing the parse.
            mavenParsed = MavenPoms.parse(pomFiles, root, new InMemoryExecutionContext(t -> {}));
        } catch (RuntimeException e) {
            return parse(XmlParser.builder(), pomFiles, root, ctx);
        }

        List<SourceFile> poms = new ArrayList<>();
        List<Path> unresolved = new ArrayList<>();
        for (SourceFile parsed : mavenParsed) {
            if (parsed.getMarkers().findFirst(MavenResolutionResult.class).isPresent()) {
                poms.add(parsed);
            } else {
                unresolved.add(root.resolve(parsed.getSourcePath()));
            }
        }
        poms.addAll(parse(XmlParser.builder(), unresolved, root, ctx));
        return poms;
    }

    private static List<SourceFile> parse(Parser.Builder builder, List<Path> files, Path root, ExecutionContext ctx) {
        return files.isEmpty()
                ? List.of()
                : builder.build().parse(files, root, ctx).toList();
    }

    private static String extension(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }
}
