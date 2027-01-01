package io.github.atunkodev.core.recipe;

import io.github.atunkodev.core.config.ConfigDirs;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.logging.Logger;

/**
 * Locates user-authored declarative recipe YAML files. Files are auto-discovered from the {@code recipes} directory
 * of the atunko config dir (see {@link ConfigDirs}); loading and failure isolation are {@link EnvironmentProvider}'s
 * job.
 */
public final class UserRecipeFiles {

    private static final Logger LOG = Logger.getLogger(UserRecipeFiles.class.getName());

    private UserRecipeFiles() {}

    /** The {@code *.yml}/{@code *.yaml} files in {@code dir}, sorted by filename — empty when it is no directory. */
    @Requirements({"atunko:CORE_0020.2"})
    public static List<Path> discover(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(UserRecipeFiles::isYamlFile)
                    .sorted()
                    .toList();
        } catch (IOException e) {
            LOG.warning(() -> "Could not list user recipe files in " + dir + ": " + e);
            return List.of();
        }
    }

    /** Auto-discovered recipe YAML files from the config dir's {@code recipes} directory. */
    @Requirements({"atunko:CORE_0020.2"})
    public static List<Path> discoverDefault() {
        return discover(ConfigDirs.recipesDir());
    }

    /**
     * Names and contents of the config dir's recipe files, to compare with {@link
     * EnvironmentProvider#recipeFilesFingerprint()}.
     */
    @Requirements({"atunko:CORE_0020.4"})
    public static String defaultFingerprint() {
        StringBuilder fingerprint = new StringBuilder();
        for (Path file : discoverDefault()) {
            try {
                fingerprint.append(fingerprint(file, Files.readAllBytes(file)));
            } catch (IOException e) {
                fingerprint.append(unreadable(file));
            }
        }
        return fingerprint.toString();
    }

    /** One file's part of a fingerprint. */
    static String fingerprint(Path file, byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            return file.getFileName() + ":" + HexFormat.of().formatHex(digest) + ";";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java runtime has SHA-256", e);
        }
    }

    static String unreadable(Path file) {
        return file.getFileName() + ":unreadable;";
    }

    private static boolean isYamlFile(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".yml") || name.endsWith(".yaml");
    }
}
