package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openrewrite.ExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.maven.MavenConfig;
import org.openrewrite.maven.MavenExecutionContextView;
import org.openrewrite.maven.MavenParser;
import org.openrewrite.maven.MavenSettings;

/** Finds the poms of a build and parses them the way Maven would resolve them. */
final class MavenPoms {

    static final String POM = "pom.xml";

    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern MODULE = Pattern.compile("<(module|subproject)>([^<]+)</\\1>");
    private static final Pattern PARENT = Pattern.compile("<parent>(.*?)</parent>", Pattern.DOTALL);
    private static final Pattern RELATIVE_PATH = Pattern.compile("<relativePath>([^<]*)</relativePath>");

    private MavenPoms() {}

    /** The root pom and those of its modules, at any depth. Modules of profiles are included, active or not. */
    @Requirements({"atunko:CORE_0016.1", "atunko:CORE_0025.1"})
    static List<Path> ofBuild(Path rootPom) {
        Set<Path> poms = new LinkedHashSet<>();
        addWithModules(rootPom.toAbsolutePath().normalize(), poms);
        return List.copyOf(poms);
    }

    private static void addWithModules(Path pom, Set<Path> poms) {
        if (!Files.isRegularFile(pom) || !poms.add(pom)) {
            return;
        }
        Matcher module = MODULE.matcher(read(pom));
        while (module.find()) {
            Path declared = pom.resolveSibling(module.group(2).strip()).normalize();
            addWithModules(Files.isDirectory(declared) ? declared.resolve(POM) : declared, poms);
        }
    }

    /** The given poms and the parents they point to on disk, which may lie outside the project's directory. */
    static List<Path> withParents(Collection<Path> poms) {
        Set<Path> all = new LinkedHashSet<>();
        for (Path pom : poms) {
            Path next = pom.toAbsolutePath().normalize();
            while (next != null && Files.isRegularFile(next) && all.add(next)) {
                next = parentOf(next);
            }
        }
        return List.copyOf(all);
    }

    private static Path parentOf(Path pom) {
        Matcher parent = PARENT.matcher(read(pom));
        if (!parent.find()) {
            return null;
        }
        Matcher relativePath = RELATIVE_PATH.matcher(parent.group(1));
        String path = relativePath.find() ? relativePath.group(1).strip() : "../" + POM;
        if (path.isEmpty()) {
            return null;
        }
        Path declared = pom.resolveSibling(path).normalize();
        return Files.isDirectory(declared) ? declared.resolve(POM) : declared;
    }

    /**
     * Parses the poms in one call, so that they resolve against each other, using the settings of the user and the
     * {@code .mvn/maven.config} of the project. Parents outside the given poms are used but not returned.
     */
    @Requirements({"atunko:CORE_0016.1"})
    static List<SourceFile> parse(List<Path> poms, Path projectDir, ExecutionContext ctx) {
        MavenSettings settings = MavenSettings.readMavenSettingsFromDisk(ctx);
        if (settings != null) {
            MavenExecutionContextView.view(ctx).setMavenSettings(settings);
        }
        Set<Path> requested = new LinkedHashSet<>();
        poms.forEach(p -> requested.add(projectDir.relativize(p)));
        return MavenParser.builder()
                .mavenConfig(MavenConfig.read(projectDir, ctx))
                .build()
                .parse(withParents(poms), projectDir, ctx)
                .filter(s -> requested.contains(s.getSourcePath()))
                .toList();
    }

    private static String read(Path pom) {
        try {
            // Element names and paths are ASCII in practice, and this decoding never fails.
            String xml = Files.readString(pom, java.nio.charset.StandardCharsets.ISO_8859_1);
            return COMMENT.matcher(xml).replaceAll("");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
