package io.github.atunkodev.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.atunkodev.core.config.ConfigExportService.ExportMode;
import io.github.atunkodev.core.config.ConfigExportService.Format;
import io.github.reqstool.annotations.SVCs;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConfigExportServiceTest {

    private final ConfigExportService service = new ConfigExportService();

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportToGradleGeneratesActiveRecipeBlock() {
        RunConfig config = new RunConfig(List.of(
                new RecipeEntry("org.openrewrite.java.cleanup.RemoveUnusedImports"),
                new RecipeEntry("org.openrewrite.java.format.AutoFormat")));

        String output = service.exportToGradle(config);

        assertThat(output).contains("rewrite {");
        assertThat(output).contains("activeRecipe(");
        assertThat(output).contains("\"org.openrewrite.java.cleanup.RemoveUnusedImports\"");
        assertThat(output).contains("\"org.openrewrite.java.format.AutoFormat\"");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportToMavenGeneratesPluginBlock() {
        RunConfig config = new RunConfig(List.of(
                new RecipeEntry("org.openrewrite.java.cleanup.RemoveUnusedImports"),
                new RecipeEntry("org.openrewrite.java.format.AutoFormat")));

        String output = service.exportToMaven(config);

        assertThat(output).contains("<groupId>org.openrewrite.maven</groupId>");
        assertThat(output).contains("<artifactId>rewrite-maven-plugin</artifactId>");
        assertThat(output).contains("<activeRecipes>");
        assertThat(output).contains("<recipe>org.openrewrite.java.cleanup.RemoveUnusedImports</recipe>");
        assertThat(output).contains("<recipe>org.openrewrite.java.format.AutoFormat</recipe>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportToGradleWithOptionsIncludesRecipeName() {
        RunConfig config = new RunConfig(List.of(
                new RecipeEntry("org.openrewrite.java.ChangeMethodName", Map.of("methodPattern", "foo"), null)));

        String output = service.exportToGradle(config);

        assertThat(output).contains("- org.openrewrite.java.ChangeMethodName:", "methodPattern: \"foo\"");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void exportToMavenWithSingleRecipeHasNoTrailingComma() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry("org.openrewrite.java.cleanup.RemoveUnusedImports")));

        String output = service.exportToMaven(config);

        assertThat(output).doesNotContain(",");
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.33"})
    void fullGradleIncludesPluginsRepositoriesAndRewriteBlocks() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry("org.openrewrite.java.cleanup.RemoveUnusedImports")));

        String output = service.exportToGradle(config, ExportMode.FULL);

        assertThat(output).contains("plugins {");
        assertThat(output).contains("repositories {");
        assertThat(output).contains("rewrite {");
        assertThat(output).contains("activeRecipe(");
        assertThat(output).contains("\"org.openrewrite.java.cleanup.RemoveUnusedImports\"");
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.34"})
    void fullMavenIncludesXmlDeclarationAndAtunkoGroupId() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry("org.openrewrite.java.cleanup.RemoveUnusedImports")));

        String output = service.exportToMaven(config, ExportMode.FULL);

        assertThat(output).contains("<?xml");
        assertThat(output).contains("<groupId>io.github.atunkodev</groupId>");
        assertThat(output).contains("<recipe>org.openrewrite.java.cleanup.RemoveUnusedImports</recipe>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void noArgGradleMethodReturnsMinimalSnippet() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry("org.openrewrite.java.cleanup.RemoveUnusedImports")));

        String output = service.exportToGradle(config);

        assertThat(output).doesNotContain("plugins {");
        assertThat(output).doesNotContain("repositories {");
        assertThat(output).contains("rewrite {");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009"})
    void noArgMavenMethodReturnsMinimalSnippet() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry("org.openrewrite.java.cleanup.RemoveUnusedImports")));

        String output = service.exportToMaven(config);

        assertThat(output).doesNotContain("<?xml");
        assertThat(output).doesNotContain("<groupId>io.github.atunkodev</groupId>");
        assertThat(output).contains("<groupId>org.openrewrite.maven</groupId>");
    }

    private static final String JACKSON_3 = "org.openrewrite.java.jackson.UpgradeJackson_2_3";
    private static final String CHANGE_METHOD = "org.openrewrite.java.ChangeMethodName";

    @Test
    @SVCs({"atunko:SVC_CORE_0009.3"})
    void exportNamesTheCatalogPluginVersions() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry(CHANGE_METHOD)));

        assertThat(service.exportToGradle(config, ExportMode.FULL))
                .contains("id 'org.openrewrite.rewrite' version '7.39.0'");
        assertThat(service.exportToMaven(config)).contains("<version>6.46.1</version>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.2"})
    void exportDeclaresTheRecipeModules() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry(JACKSON_3), new RecipeEntry(CHANGE_METHOD)));

        for (ExportMode mode : ExportMode.values()) {
            assertThat(service.exportToGradle(config, mode))
                    .containsPattern("rewrite\\(\"org.openrewrite.recipe:rewrite-jackson:[0-9.]+\"\\)")
                    .doesNotContain("by hand");
            assertThat(service.exportToMaven(config, mode))
                    .contains("<dependencies>")
                    .contains("<artifactId>rewrite-jackson</artifactId>")
                    .doesNotContain("by hand");
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.2"})
    void exportOfPluginRecipesDeclaresNoModules() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry(CHANGE_METHOD)));

        assertThat(service.exportToGradle(config)).doesNotContain("dependencies");
        assertThat(service.exportToMaven(config)).doesNotContain("<dependencies>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.2"})
    void exportMarksRecipesOfUnknownOrigin() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry("com.example.MyRecipe")));

        assertThat(service.exportToGradle(config)).contains("// Add the module of com.example.MyRecipe by hand");
        assertThat(service.exportToMaven(config)).contains("<!-- Add the module of com.example.MyRecipe by hand -->");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.1"})
    void exportWithOptionsActivatesADeclarativeRecipeKeepingOrder() throws Exception {
        RunConfig config = new RunConfig(List.of(
                new RecipeEntry(JACKSON_3),
                new RecipeEntry(CHANGE_METHOD, Map.of("methodPattern", "a.B c(..)", "newMethodName", "d: #e"), null)));

        ConfigExportService.Export export = service.export(config, Format.GRADLE, ExportMode.MINIMAL);

        assertThat(export.build())
                .contains("activeRecipe(\"io.github.atunkodev.ExportedRecipes\")")
                .contains("rewrite-jackson");
        Map<?, ?> yaml = YamlMappers.configMapper().readValue(export.rewriteYml(), Map.class);
        assertThat(yaml.get("type")).isEqualTo("specs.openrewrite.org/v1beta/recipe");
        assertThat(yaml.get("name")).isEqualTo("io.github.atunkodev.ExportedRecipes");
        assertThat(yaml.get("recipeList"))
                .isEqualTo(List.of(
                        JACKSON_3,
                        Map.of(CHANGE_METHOD, Map.of("methodPattern", "a.B c(..)", "newMethodName", "d: #e"))));
        assertThat(service.exportToGradle(config)).contains("rewrite.yml").contains("recipeList:");
        assertThat(service.export(config, Format.MAVEN, ExportMode.MINIMAL).build())
                .contains("<recipe>io.github.atunkodev.ExportedRecipes</recipe>")
                .contains("<resolvePropertiesInYaml>false</resolvePropertiesInYaml>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.1"})
    void exportWithoutOptionsNeedsNoRewriteYml() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry(CHANGE_METHOD, Map.of(), List.of())));

        assertThat(service.export(config, Format.MAVEN, ExportMode.FULL).rewriteYml())
                .isNull();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.1"})
    void exportRejectsExclusions() {
        RunConfig config = new RunConfig(List.of(new RecipeEntry(JACKSON_3, null, List.of("a.Sub"))));

        assertThatThrownBy(() -> service.exportToGradle(config))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(JACKSON_3);
    }
}
