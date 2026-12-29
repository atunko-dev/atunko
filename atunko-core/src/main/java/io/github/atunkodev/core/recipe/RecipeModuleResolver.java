package io.github.atunkodev.core.recipe;

import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.maven.MavenExecutionContextView;
import org.openrewrite.maven.MavenParser;
import org.openrewrite.maven.MavenSettings;
import org.openrewrite.maven.cache.LocalMavenArtifactCache;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.maven.tree.ResolvedDependency;
import org.openrewrite.maven.tree.Scope;
import org.openrewrite.maven.utilities.MavenArtifactDownloader;

/**
 * Downloads the configured recipe modules and their dependencies with OpenRewrite's own Maven support. The jar list of
 * a successful resolution is remembered per configuration, so later runs need no repository access.
 */
public class RecipeModuleResolver {

    private static final Logger LOG = Logger.getLogger(RecipeModuleResolver.class.getName());

    /** A downloaded jar and the {@code groupId:artifactId:version} it was downloaded as. */
    public record Artifact(String coordinates, Path jar) {}

    /** The downloaded artifacts and one warning per module or artifact that could not be had. */
    public record Resolution(List<Artifact> artifacts, List<String> warnings) {

        /** The downloaded jar files. */
        public List<Path> jars() {
            return artifacts.stream().map(Artifact::jar).toList();
        }
    }

    private final Path cacheDir;
    private final Path settingsFile;

    /**
     * @param cacheDir where jars and remembered resolutions are kept
     * @param settingsFile Maven settings to use, or {@code null} for the user's own
     */
    public RecipeModuleResolver(Path cacheDir, Path settingsFile) {
        this.cacheDir = cacheDir;
        this.settingsFile = settingsFile;
    }

    @Requirements({"atunko:CORE_0027.1", "atunko:CORE_0027.2"})
    public Resolution resolve(RecipeModulesConfig config) {
        if (config.modules().isEmpty()) {
            return new Resolution(List.of(), List.of());
        }
        Path lock = cacheDir.resolve(RecipeModulesConfig.sha256(config.toString()) + ".classpath");
        List<Artifact> remembered = remembered(lock);
        if (!remembered.isEmpty()) {
            return new Resolution(remembered, List.of());
        }
        LOG.info(() -> "Downloading " + config.modules().size() + " recipe module(s)...");
        List<String> warnings = new ArrayList<>();
        Set<Artifact> jars = new LinkedHashSet<>();
        try {
            jars.addAll(download(config, config.modules(), warnings));
        } catch (RuntimeException e) {
            // Resolve one at a time so that a single bad module does not take the others down.
            for (String module : config.modules()) {
                try {
                    jars.addAll(download(config, List.of(module), warnings));
                } catch (RuntimeException single) {
                    warnings.add("Could not load recipe module " + module + ": " + single.getMessage());
                }
            }
        }
        if (warnings.isEmpty()) {
            remember(lock, jars);
        }
        return new Resolution(List.copyOf(jars), List.copyOf(warnings));
    }

    private List<Artifact> download(RecipeModulesConfig config, List<String> modules, List<String> warnings) {
        List<Throwable> failures = new ArrayList<>();
        ExecutionContext ctx = new InMemoryExecutionContext(failures::add);
        MavenSettings settings = settingsFile == null
                ? MavenSettings.readMavenSettingsFromDisk(ctx)
                : MavenSettings.parse(settingsFile, ctx);
        if (settings != null) {
            MavenExecutionContextView.view(ctx).setMavenSettings(settings);
        }
        SourceFile pom = MavenParser.builder()
                .build()
                .parse(ctx, pom(config, modules))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("could not read the generated POM"));
        MavenResolutionResult result = pom.getMarkers()
                .findFirst(MavenResolutionResult.class)
                .orElseThrow(() -> new IllegalStateException(describe(failures)));
        List<ResolvedDependency> dependencies = result.getDependencies().getOrDefault(Scope.Runtime, List.of());
        for (String module : modules) {
            String prefix = module.substring(0, module.lastIndexOf(':') + 1);
            if (dependencies.stream().noneMatch(d -> (d.getGroupId() + ":" + d.getArtifactId() + ":").equals(prefix))) {
                throw new IllegalStateException(describe(failures));
            }
        }
        MavenArtifactDownloader downloader = new MavenArtifactDownloader(
                new LocalMavenArtifactCache(cacheDir.resolve("artifacts")), settings, failures::add, ctx);
        List<Artifact> jars = new ArrayList<>();
        for (ResolvedDependency dependency : dependencies) {
            if (dependency.getType() != null && !"jar".equals(dependency.getType())) {
                continue;
            }
            Path jar = downloader.downloadArtifact(dependency);
            if (jar != null) {
                jars.add(new Artifact(
                        dependency.getGroupId() + ":" + dependency.getArtifactId() + ":" + dependency.getVersion(),
                        jar));
            } else {
                warnings.add("Could not download " + dependency.getGav() + ": " + describe(failures));
            }
        }
        return jars;
    }

    private static String pom(RecipeModulesConfig config, List<String> modules) {
        StringBuilder xml = new StringBuilder("<project><modelVersion>4.0.0</modelVersion>")
                .append("<groupId>io.github.atunkodev.local</groupId><artifactId>recipe-modules</artifactId>")
                .append("<version>1</version><repositories>");
        for (RecipeModulesConfig.Repository repository : config.repositories()) {
            xml.append("<repository><id>")
                    .append(escape(repository.id()))
                    .append("</id><url>")
                    .append(escape(repository.url()))
                    .append("</url></repository>");
        }
        xml.append("</repositories><dependencies>");
        for (String module : modules) {
            String[] gav = module.split(":", -1);
            xml.append("<dependency><groupId>")
                    .append(gav[0])
                    .append("</groupId><artifactId>")
                    .append(gav[1])
                    .append("</artifactId><version>")
                    .append(gav[2])
                    .append("</version></dependency>");
        }
        return xml.append("</dependencies></project>").toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String describe(List<Throwable> failures) {
        return failures.isEmpty()
                ? "not found in any configured repository"
                : failures.get(failures.size() - 1).getMessage();
    }

    private static List<Artifact> remembered(Path lock) {
        try {
            if (!Files.isRegularFile(lock)) {
                return List.of();
            }
            List<Artifact> artifacts = new ArrayList<>();
            for (String line : Files.readAllLines(lock, StandardCharsets.UTF_8)) {
                int tab = line.indexOf('\t');
                if (tab < 0 || !Files.isRegularFile(Path.of(line.substring(tab + 1)))) {
                    return List.of();
                }
                artifacts.add(new Artifact(line.substring(0, tab), Path.of(line.substring(tab + 1))));
            }
            return artifacts;
        } catch (IOException e) {
            return List.of();
        }
    }

    private void remember(Path lock, Set<Artifact> artifacts) {
        try {
            Files.createDirectories(cacheDir);
            List<String> lines = artifacts.stream()
                    .map(artifact -> artifact.coordinates() + "\t" + artifact.jar())
                    .toList();
            // Replaced in one step: a partly written list would pass for a smaller, complete one.
            Path temporary = Files.createTempFile(cacheDir, "classpath", ".tmp");
            try {
                Files.write(temporary, lines, StandardCharsets.UTF_8);
                Files.move(temporary, lock, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException e) {
            LOG.warning(() -> "Could not remember the recipe module download: " + e);
        }
    }
}
