package io.github.atunkodev.core.recipe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.github.atunkodev.core.config.ConfigDirs;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The user's {@code recipe-modules.yml}: recipe modules atunko does not ship, to be downloaded from the user's Maven
 * repositories. Holds no secrets — credentials come from Maven's {@code settings.xml}.
 */
public record RecipeModulesConfig(List<Repository> repositories, List<String> modules) {

    /** A repository; {@code id} matches a {@code <server>} in {@code settings.xml} when it needs credentials. */
    public record Repository(String id, String url) {}

    // Strict on purpose: these values are written into a POM, so nothing that could be markup gets through.
    private static final Pattern COORDINATE = Pattern.compile("[\\w.-]+:[\\w.-]+:[\\w.+-]+");

    public RecipeModulesConfig {
        repositories = List.copyOf(repositories);
        modules = List.copyOf(modules);
    }

    public static RecipeModulesConfig empty() {
        return new RecipeModulesConfig(List.of(), List.of());
    }

    /** A configuration and the fingerprint of the very content it was read from. */
    public record Snapshot(RecipeModulesConfig config, String fingerprint) {}

    /**
     * Reads the file, returning an empty configuration when it does not exist. Malformed entries are skipped, each
     * adding one line to {@code warnings}.
     */
    @Requirements({"atunko:CORE_0027.1", "atunko:CORE_0027.2"})
    public static RecipeModulesConfig read(Path file, List<String> warnings) {
        return snapshot(file, warnings).config();
    }

    /** Like {@link #read}, also fingerprinting the content that was read. */
    @Requirements({"atunko:CORE_0027.3"})
    public static Snapshot snapshot(Path file, List<String> warnings) {
        if (!Files.isRegularFile(file)) {
            return new Snapshot(empty(), "");
        }
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            warnings.add("Skipping unreadable recipe module file " + file + ": " + e.getMessage());
            return new Snapshot(empty(), "");
        }
        return new Snapshot(parse(file, content, warnings), sha256(content));
    }

    private static RecipeModulesConfig parse(Path file, String content, List<String> warnings) {
        try {
            JsonNode root = new ObjectMapper(new YAMLFactory()).readTree(content);
            if (!(root.isObject() || root.isNull() || root.isMissingNode())) {
                warnings.add("Skipping malformed recipe module file " + file + ": expected 'modules' and a list");
                return empty();
            }
            for (String key : List.of("repositories", "modules")) {
                JsonNode value = root.path(key);
                if (!(value.isArray() || value.isNull() || value.isMissingNode())) {
                    warnings.add("Skipping '" + key + "' in " + file + ": expected a list");
                }
            }
            List<Repository> repositories = new ArrayList<>();
            List<String> modules = new ArrayList<>();
            for (JsonNode node : list(root, "repositories")) {
                String url = node.isTextual() ? node.asText() : node.path("url").asText("");
                String id = node.path("id").asText("atunko-" + repositories.size());
                if (url.isBlank()) {
                    warnings.add("Skipping a repository without url in " + file);
                } else {
                    repositories.add(new Repository(id, url));
                }
            }
            for (JsonNode node : list(root, "modules")) {
                String module = node.asText("");
                if (COORDINATE.matcher(module).matches()) {
                    modules.add(module);
                } else {
                    warnings.add("Skipping '" + module + "' in " + file + ": expected groupId:artifactId:version");
                }
            }
            return new RecipeModulesConfig(repositories, modules);
        } catch (IOException e) {
            warnings.add("Skipping malformed recipe module file " + file + ": " + e.getMessage());
            return empty();
        }
    }

    private static Iterable<JsonNode> list(JsonNode root, String key) {
        JsonNode value = root.path(key);
        return value.isArray() ? value : List.of();
    }

    /** The configured file in the atunko config dir. */
    public static Path defaultFile() {
        return ConfigDirs.recipeModulesFile();
    }

    /** Where to look when a recipe is missing. */
    public static String missingRecipeHint() {
        return "Some recipe modules are not shipped with atunko: list them in " + defaultFile();
    }

    /** A hint for catalog listings while no module file exists. */
    public static Optional<String> catalogHint() {
        return Files.exists(defaultFile()) ? Optional.empty() : Optional.of(missingRecipeHint());
    }

    /** Identifies the content of {@code file}; empty when there is none. */
    @Requirements({"atunko:CORE_0027.3"})
    public static String fingerprint(Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                return "";
            }
            return sha256(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return "";
        }
    }

    static String sha256(String text) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
