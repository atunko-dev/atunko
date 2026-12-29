package io.github.atunkodev.core.recipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.Recipe;
import org.openrewrite.java.ChangeType;

class RecipeActivatorTest {

    private static final String CHANGE_TYPE = "org.openrewrite.java.ChangeType";

    private static final RecipeActivator ACTIVATOR = new RecipeActivator(new EnvironmentProvider());

    private static Recipe activate(String name, Map<String, Object> options) {
        return ACTIVATOR.activate(new RecipeEntry(name, options, null));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.4"})
    void appliesTextAndBooleanOptions() {
        Map<String, Object> asBoolean = Map.of(
                "oldFullyQualifiedTypeName", "a.B", "newFullyQualifiedTypeName", "c.D", "ignoreDefinition", true);
        Map<String, Object> asText = Map.of(
                "oldFullyQualifiedTypeName", "a.B", "newFullyQualifiedTypeName", "c.D", "ignoreDefinition", "true");

        assertThat(activate(CHANGE_TYPE, asBoolean)).isInstanceOfSatisfying(ChangeType.class, r -> {
            assertThat(r.getOldFullyQualifiedTypeName()).isEqualTo("a.B");
            assertThat(r.getNewFullyQualifiedTypeName()).isEqualTo("c.D");
            assertThat(r.getIgnoreDefinition()).isTrue();
        });
        assertThat(activate(CHANGE_TYPE, asText)).isEqualTo(activate(CHANGE_TYPE, asBoolean));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.4"})
    void appliesListOptions() {
        Recipe recipe =
                activate("org.openrewrite.java.search.FindComments", Map.of("patterns", List.of("a.One", "b.Two")));

        assertThat(recipe.toString()).contains("a.One", "b.Two");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.5"})
    void rejectsAnUnknownOption() {
        assertThatThrownBy(() -> activate("org.openrewrite.java.RemoveUnusedImports", Map.of("nope", "x")))
                .hasMessage("unknown option nope");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.5"})
    void rejectsAValueOfTheWrongType() {
        assertThatThrownBy(() -> activate(
                        CHANGE_TYPE,
                        Map.of(
                                "oldFullyQualifiedTypeName", "a.B",
                                "newFullyQualifiedTypeName", "c.D",
                                "ignoreDefinition", "maybe")))
                .hasMessageStartingWith("invalid option value")
                .hasMessageContaining("maybe");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.5"})
    void namesOnlyTheRequiredOptionsThatAreMissing() {
        assertThatThrownBy(() -> activate(CHANGE_TYPE, Map.of("oldFullyQualifiedTypeName", "a.B")))
                .hasMessage("missing required option newFullyQualifiedTypeName");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.5"})
    void namesTheMissingOptionWhenTheRecipesOwnValidationThrows() {
        assertThatThrownBy(() -> activate("io.github.atunkodev.core.testrecipes.ValidationThrows", Map.of()))
                .hasMessage("missing required option version");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.5"})
    void acceptsARecipeThatDeclaresNothingRequiredButFailsItsOwnValidation() {
        assertThatCode(() -> activate("io.github.atunkodev.core.testrecipes.ValidationFails", Map.of()))
                .doesNotThrowAnyException();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.5"})
    void rejectsARecipeFileWithAMisconfiguredSubRecipe(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("rewrite.yml"), """
            type: specs.openrewrite.org/v1beta/recipe
            name: com.ex.Broken
            displayName: Broken
            description: Lacks an option.
            recipeList:
              - org.openrewrite.java.ChangeType:
                  oldFullyQualifiedTypeName: a.B
            """);
        RecipeActivator activator = new RecipeActivator(new EnvironmentProvider(List.of(), List.of(file)));

        assertThatThrownBy(() -> activator.activate(new RecipeEntry("com.ex.Broken")))
                .hasMessageContaining("newFullyQualifiedTypeName");
        assertThatThrownBy(() -> activator.activate(new RecipeEntry("com.ex.Broken", Map.of("x", "y"), null)))
                .hasMessage("unknown option x");
    }
}
