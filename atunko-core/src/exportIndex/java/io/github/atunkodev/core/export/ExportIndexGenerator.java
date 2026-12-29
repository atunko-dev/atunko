package io.github.atunkodev.core.export;

import java.io.IOException;
import java.io.Writer;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.openrewrite.Recipe;
import org.openrewrite.config.ClasspathScanningLoader;

/**
 * Writes the resources the config export reads: the plugin versions, and the recipe module of every bundled recipe.
 *
 * <p>Arguments: output directory, Maven plugin version, Gradle plugin version, then {@code group:name:version=jar}
 * for each OpenRewrite artifact.
 */
public final class ExportIndexGenerator {

    /** Modules of this group must be declared in an export; other OpenRewrite groups ship with the plugins. */
    private static final String RECIPE_MODULE_PREFIX = "org.openrewrite.recipe:";

    private ExportIndexGenerator() {}

    public static void main(String[] args) throws IOException {
        Path directory = Path.of(args[0]).resolve("io/github/atunkodev/core/config");
        Files.createDirectories(directory);

        Properties versions = new Properties();
        versions.setProperty("maven", args[1]);
        versions.setProperty("gradle", args[2]);
        write(versions, directory.resolve("export-plugin-versions.properties"));

        List<String> artifacts = new ArrayList<>(List.of(args).subList(3, args.length));
        artifacts.sort(null);

        // A recipe found in a plugin's own module needs no declaration, so those are recorded first.
        Properties modules = new Properties();
        // One loader over every jar: a recipe class may extend a class from another module.
        URL[] urls = new URL[artifacts.size()];
        for (int i = 0; i < urls.length; i++) {
            urls[i] = jar(artifacts.get(i)).toUri().toURL();
        }
        try (URLClassLoader classLoader = new URLClassLoader(urls, ExportIndexGenerator.class.getClassLoader())) {
            for (String artifact : artifacts) {
                if (!artifact.startsWith(RECIPE_MODULE_PREFIX)) {
                    index(artifact, "", classLoader, modules);
                }
            }
            for (String artifact : artifacts) {
                if (artifact.startsWith(RECIPE_MODULE_PREFIX)) {
                    index(artifact, artifact.substring(0, artifact.indexOf('=')), classLoader, modules);
                }
            }
        }
        write(modules, directory.resolve("export-recipe-modules.properties"));
    }

    private static Path jar(String artifact) {
        return Path.of(artifact.substring(artifact.indexOf('=') + 1));
    }

    private static void index(String artifact, String coordinates, ClassLoader classLoader, Properties modules) {
        ClasspathScanningLoader loader =
                new ClasspathScanningLoader(jar(artifact), new Properties(), List.of(), classLoader);
        for (Recipe recipe : loader.listRecipes()) {
            modules.putIfAbsent(recipe.getName(), coordinates);
        }
    }

    private static void write(Properties properties, Path file) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            properties.store(writer, null);
        }
    }
}
