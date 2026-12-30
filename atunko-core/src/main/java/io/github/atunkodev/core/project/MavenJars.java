package io.github.atunkodev.core.project;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.openrewrite.maven.cache.MavenArtifactCache;
import org.openrewrite.maven.tree.ResolvedDependency;

/**
 * Library jars from the user's local Maven repository. What is missing there is downloaded to a cache of Atunko's own,
 * so that the user's repository only ever holds what Maven itself put in it.
 */
final class MavenJars implements MavenArtifactCache {

    private final Path localRepository;
    private final Path ownCache;

    MavenJars(Path localRepository) {
        this(localRepository, defaultCache());
    }

    MavenJars(Path localRepository, Path ownCache) {
        this.localRepository = localRepository;
        this.ownCache = ownCache;
    }

    private static Path defaultCache() {
        String xdg = System.getenv("XDG_CACHE_HOME");
        Path base = xdg != null && !xdg.isBlank() ? Path.of(xdg) : Path.of(System.getProperty("user.home"), ".cache");
        // OpenRewrite recognises coordinates in paths below a directory with this name.
        return base.resolve("atunko").resolve("maven").resolve("repository");
    }

    @Override
    public @Nullable Path getArtifact(ResolvedDependency dependency) {
        Path relative = pathOf(dependency);
        for (Path root : new Path[] {localRepository, ownCache}) {
            Path jar = root.resolve(relative);
            if (Files.isRegularFile(jar)) {
                return jar;
            }
        }
        return null;
    }

    @Override
    public @Nullable Path putArtifact(
            ResolvedDependency dependency, @Nullable InputStream content, Consumer<Throwable> onError) {
        if (content == null) {
            return null;
        }
        Path jar = ownCache.resolve(pathOf(dependency));
        try (InputStream in = content) {
            Files.createDirectories(jar.getParent());
            // Moved into place when complete: an interrupted download must not leave half a jar behind.
            Path partial = Files.createTempFile(jar.getParent(), "download", ".part");
            try {
                Files.copy(in, partial, StandardCopyOption.REPLACE_EXISTING);
                Files.move(partial, jar, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(partial);
            }
            return jar;
        } catch (IOException e) {
            onError.accept(e);
            return null;
        }
    }

    private static Path pathOf(ResolvedDependency dependency) {
        String version = dependency.getVersion();
        String fileVersion =
                dependency.getDatedSnapshotVersion() != null ? dependency.getDatedSnapshotVersion() : version;
        String classifier = dependency.getClassifier() != null ? "-" + dependency.getClassifier() : "";
        return Path.of(
                dependency.getGroupId().replace('.', '/'),
                dependency.getArtifactId(),
                version,
                dependency.getArtifactId() + "-" + fileVersion + classifier + ".jar");
    }
}
