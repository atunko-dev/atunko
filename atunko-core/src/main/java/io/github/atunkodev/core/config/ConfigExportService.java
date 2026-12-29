package io.github.atunkodev.core.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.github.atunkodev.core.recipe.EnvironmentProvider;
import io.github.atunkodev.core.recipe.RecipeModulesConfig;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Exports run configurations to native Maven/Gradle plugin formats.
 */
@Requirements({"atunko:CORE_0009"})
public class ConfigExportService {

    private static final Properties PLUGIN_VERSIONS = load("export-plugin-versions.properties");
    private static final Properties RECIPE_MODULES = load("export-recipe-modules.properties");
    private static final String EXPORTED_RECIPE_NAME = "io.github.atunkodev.ExportedRecipes";
    private static final String EXPORT_GROUP_ID = "io.github.atunkodev";
    private static final String EXPORT_ARTIFACT_ID = "atunko-rewrite";
    private static final String EXPORT_VERSION = "0.1.0-SNAPSHOT";

    /** Recipes of the user's configured modules, which the build-time index cannot know. */
    private final Supplier<Map<String, String>> moduleRecipes;

    public ConfigExportService() {
        this(ConfigExportService::configuredModuleRecipes);
    }

    ConfigExportService(Supplier<Map<String, String>> moduleRecipes) {
        this.moduleRecipes = moduleRecipes;
    }

    // Scanning is slow, so it only happens when there is a module file and a recipe the index does not have.
    private static Map<String, String> configuredModuleRecipes() {
        return Files.exists(RecipeModulesConfig.defaultFile()) ? new EnvironmentProvider().moduleRecipes() : Map.of();
    }

    /** Controls whether to emit a minimal plugin snippet or a full standalone build file. */
    public enum ExportMode {
        MINIMAL,
        FULL
    }

    /** The build tool whose OpenRewrite plugin an export configures. */
    public enum Format {
        GRADLE,
        MAVEN
    }

    /**
     * An exported configuration.
     *
     * @param build the build file or plugin snippet
     * @param rewriteYml content of the {@code rewrite.yml} the build file needs, or null if it needs none
     */
    public record Export(
            Format format, String build, @Nullable String rewriteYml) {

        /** Both documents in one text, the second introduced by a comment that names it. */
        public String combined() {
            if (rewriteYml == null) {
                return build;
            }
            String separator = "---- rewrite.yml: save as a separate file next to the build file ----";
            return build
                    + "\n"
                    + (format == Format.GRADLE
                            ? "// " + separator
                            : "<!-- " + separator.replace("----", "====") + " -->")
                    + "\n"
                    + rewriteYml;
        }
    }

    /**
     * Exports a RunConfig to Gradle rewrite plugin format.
     *
     * @param config the run configuration to export
     * @return a Gradle configuration snippet, followed by {@code rewrite.yml} content if recipe options need one
     */
    public String exportToGradle(RunConfig config) {
        return exportToGradle(config, ExportMode.MINIMAL);
    }

    /**
     * Exports a RunConfig to Gradle rewrite plugin format.
     *
     * @param config the run configuration to export
     * @param mode MINIMAL for a plugin snippet, FULL for a standalone build file
     * @return the build configuration, followed by {@code rewrite.yml} content if recipe options need one
     */
    public String exportToGradle(RunConfig config, ExportMode mode) {
        return export(config, Format.GRADLE, mode).combined();
    }

    /**
     * Exports a RunConfig to Maven openrewrite plugin format.
     *
     * @param config the run configuration to export
     * @return a Maven configuration snippet, followed by {@code rewrite.yml} content if recipe options need one
     */
    public String exportToMaven(RunConfig config) {
        return exportToMaven(config, ExportMode.MINIMAL);
    }

    /**
     * Exports a RunConfig to Maven openrewrite plugin format.
     *
     * @param config the run configuration to export
     * @param mode MINIMAL for a plugin snippet, FULL for a standalone build file
     * @return the build configuration, followed by {@code rewrite.yml} content if recipe options need one
     */
    public String exportToMaven(RunConfig config, ExportMode mode) {
        return export(config, Format.MAVEN, mode).combined();
    }

    /**
     * Exports a RunConfig, keeping the build configuration and {@code rewrite.yml} apart.
     *
     * @param config the run configuration to export
     * @param format the build tool to export for
     * @param mode MINIMAL for a plugin snippet, FULL for a standalone build file
     * @return the exported documents
     * @throws IllegalArgumentException if an entry excludes recipes, which the build plugins cannot express
     */
    @Requirements({"atunko:CORE_0009.1"})
    public Export export(RunConfig config, Format format, ExportMode mode) {
        for (RecipeEntry entry : config.recipes()) {
            if (entry.exclude() != null && !entry.exclude().isEmpty()) {
                throw new IllegalArgumentException("Cannot export " + entry.name()
                        + ": the OpenRewrite build plugins cannot exclude sub-recipes " + entry.exclude());
            }
        }
        boolean hasOptions = config.recipes().stream().anyMatch(ConfigExportService::hasOptions);
        List<String> active = hasOptions
                ? List.of(EXPORTED_RECIPE_NAME)
                : config.recipes().stream().map(RecipeEntry::name).toList();

        Set<String> modules = new LinkedHashSet<>();
        List<String> unknown = new ArrayList<>();
        // A module of the user's own may only exist in the user's repositories, so a full build file must name them.
        // The ids are kept, because Maven finds the credentials in settings.xml by repository id.
        List<RecipeModulesConfig.Repository> repositories = collectModules(config, modules, unknown)
                ? RecipeModulesConfig.read(RecipeModulesConfig.defaultFile(), new ArrayList<>())
                        .repositories()
                : List.of();

        String build = format == Format.GRADLE
                ? gradle(mode, active, modules, unknown, repositories)
                : maven(mode, active, modules, unknown, hasOptions, repositories);
        return new Export(format, build, hasOptions ? rewriteYml(config) : null);
    }

    private static boolean hasOptions(RecipeEntry entry) {
        return entry.options() != null && !entry.options().isEmpty();
    }

    /** Fills in the modules to declare and returns whether any of them is one of the user's configured modules. */
    @Requirements({"atunko:CORE_0009.2"})
    private boolean collectModules(RunConfig config, Set<String> modules, List<String> unknown) {
        Map<String, String> configured = null;
        boolean usesConfigured = false;
        for (RecipeEntry entry : config.recipes()) {
            String module = RECIPE_MODULES.getProperty(entry.name());
            if (module == null) {
                configured = configured == null ? moduleRecipes.get() : configured;
                module = configured.get(entry.name());
                usesConfigured |= module != null;
            }
            if (module == null) {
                unknown.add(entry.name());
            } else if (!module.isEmpty()) {
                modules.add(module);
            }
        }
        return usesConfigured;
    }

    private static String gradle(
            ExportMode mode,
            List<String> active,
            Set<String> modules,
            List<String> unknown,
            List<RecipeModulesConfig.Repository> repositories) {
        StringBuilder out = new StringBuilder();
        if (mode == ExportMode.FULL) {
            out.append("plugins {\n    id 'java'\n    id 'org.openrewrite.rewrite' version '")
                    .append(pluginVersion("gradle"))
                    .append("'\n}\n\nrepositories {\n    mavenCentral()\n");
            repositories.forEach(repository -> out.append("    maven { url = '")
                    .append(repository.url().replace("\\", "\\\\").replace("'", "\\'"))
                    .append("' }\n"));
            out.append("}\n\n");
        }
        if (!modules.isEmpty() || !unknown.isEmpty()) {
            out.append("dependencies {\n");
            modules.forEach(m -> out.append("    rewrite(\"").append(m).append("\")\n"));
            unknown.forEach(
                    name -> out.append("    // Add the module of ").append(name).append(" by hand\n"));
            out.append("}\n\n");
        }
        String recipes = active.stream().map(name -> "\"" + name + "\"").collect(Collectors.joining(", "));
        return out.append("rewrite {\n    activeRecipe(")
                .append(recipes)
                .append(")\n}\n")
                .toString();
    }

    @Requirements({"atunko:CORE_0009.3"})
    private static String pluginVersion(String tool) {
        return Objects.requireNonNull(PLUGIN_VERSIONS.getProperty(tool), tool);
    }

    private static String maven(
            ExportMode mode,
            List<String> active,
            Set<String> modules,
            List<String> unknown,
            boolean hasOptions,
            List<RecipeModulesConfig.Repository> repositories) {
        StringBuilder plugin = new StringBuilder("<plugin>\n"
                + "  <groupId>org.openrewrite.maven</groupId>\n"
                + "  <artifactId>rewrite-maven-plugin</artifactId>\n"
                + "  <version>" + pluginVersion("maven") + "</version>\n"
                + "  <configuration>\n");
        if (hasOptions) {
            // Option values are literal; the plugin would otherwise substitute Maven properties into them.
            plugin.append("    <resolvePropertiesInYaml>false</resolvePropertiesInYaml>\n");
        }
        plugin.append("    <activeRecipes>\n");
        active.forEach(name -> plugin.append("      <recipe>").append(name).append("</recipe>\n"));
        plugin.append("    </activeRecipes>\n  </configuration>\n");
        if (!modules.isEmpty() || !unknown.isEmpty()) {
            plugin.append("  <dependencies>\n");
            for (String module : modules) {
                String[] gav = module.split(":", -1);
                plugin.append("    <dependency>\n      <groupId>")
                        .append(gav[0])
                        .append("</groupId>\n      <artifactId>")
                        .append(gav[1])
                        .append("</artifactId>\n      <version>")
                        .append(gav[2])
                        .append("</version>\n    </dependency>\n");
            }
            unknown.forEach(name ->
                    plugin.append("    <!-- Add the module of ").append(name).append(" by hand -->\n"));
            plugin.append("  </dependencies>\n");
        }
        plugin.append("</plugin>\n");

        if (mode == ExportMode.MINIMAL) {
            return plugin.toString();
        }
        String indentedPlugin = plugin.toString()
                .lines()
                .map(line -> line.isEmpty() ? line : "            " + line)
                .collect(Collectors.joining("\n"));
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"\n"
                + "         xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                + "         xsi:schemaLocation=\"http://maven.apache.org/POM/4.0.0"
                + " http://maven.apache.org/xsd/maven-4.0.0.xsd\">\n"
                + "    <modelVersion>4.0.0</modelVersion>\n"
                + "\n"
                + "    <groupId>"
                + EXPORT_GROUP_ID
                + "</groupId>\n"
                + "    <artifactId>"
                + EXPORT_ARTIFACT_ID
                + "</artifactId>\n"
                + "    <version>"
                + EXPORT_VERSION
                + "</version>\n"
                + "\n"
                + pluginRepositories(repositories)
                + "    <build>\n"
                + "        <plugins>\n"
                + indentedPlugin
                + "\n        </plugins>\n"
                + "    </build>\n"
                + "</project>\n";
    }

    private static String pluginRepositories(List<RecipeModulesConfig.Repository> repositories) {
        if (repositories.isEmpty()) {
            return "";
        }
        StringBuilder xml = new StringBuilder("    <pluginRepositories>\n");
        for (RecipeModulesConfig.Repository repository : repositories) {
            xml.append("        <pluginRepository>\n            <id>")
                    .append(escapeXml(repository.id()))
                    .append("</id>\n            <url>")
                    .append(escapeXml(repository.url()))
                    .append("</url>\n        </pluginRepository>\n");
        }
        return xml.append("    </pluginRepositories>\n\n").toString();
    }

    private static String escapeXml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String rewriteYml(RunConfig config) {
        List<Object> recipeList = config.recipes().stream()
                .<Object>map(entry -> hasOptions(entry) ? Map.of(entry.name(), entry.options()) : entry.name())
                .toList();
        Map<String, Object> recipe = new LinkedHashMap<>();
        recipe.put("type", "specs.openrewrite.org/v1beta/recipe");
        recipe.put("name", EXPORTED_RECIPE_NAME);
        recipe.put("displayName", "Recipes exported by atunko");
        recipe.put("description", "Runs the exported recipes with their options.");
        recipe.put("recipeList", recipeList);
        try {
            return YamlMappers.configMapper().writeValueAsString(recipe);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Properties load(String resource) {
        try (InputStream in = ConfigExportService.class.getResourceAsStream(resource)) {
            Properties properties = new Properties();
            properties.load(Objects.requireNonNull(in, resource));
            return properties;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
