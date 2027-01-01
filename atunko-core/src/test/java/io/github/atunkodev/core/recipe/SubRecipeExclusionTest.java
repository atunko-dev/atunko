package io.github.atunkodev.core.recipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.SourceFile;
import org.openrewrite.java.JavaParser;

class SubRecipeExclusionTest {

    private static final String RECIPES = """
        type: specs.openrewrite.org/v1beta/recipe
        name: test.Outer
        displayName: Outer
        description: Outer.
        recipeList:
          - test.Inner
          - org.openrewrite.java.RemoveUnusedImports
        ---
        type: specs.openrewrite.org/v1beta/recipe
        name: test.Inner
        displayName: Inner
        description: Inner.
        preconditions:
          - org.openrewrite.java.search.FindTypes:
              fullyQualifiedTypeName: java.util.ArrayList
        recipeList:
          - io.github.atunkodev.core.testrecipes.SimplifyBooleans
          - org.openrewrite.java.ChangePackage:
              oldPackageName: com.old
              newPackageName: com.fresh
        """;

    private static final String WITH_LIST = """
        package com.old;

        import java.util.ArrayList;
        import java.util.Map;

        class A {
            ArrayList<String> names;

            boolean same(boolean b) {
                return b == true;
            }
        }
        """;

    private static final String WITHOUT_LIST = """
        package com.old;

        class B {
            boolean same(boolean b) {
                return b == true;
            }
        }
        """;

    private static RecipeExecutionEngine engine;

    @BeforeAll
    static void loadRecipes(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("rewrite.yml"), RECIPES);
        EnvironmentProvider provider = new EnvironmentProvider(List.of(), List.of(file));
        provider.get();
        engine = new RecipeExecutionEngine(provider);
    }

    private static List<SourceFile> sources() {
        return JavaParser.fromJavaVersion()
                .build()
                .parse(new InMemoryExecutionContext(), WITH_LIST, WITHOUT_LIST)
                .toList();
    }

    private static List<String> run(String... exclude) {
        RecipeEntry entry = new RecipeEntry("test.Outer", null, List.of(exclude));
        return engine.execute(List.of(entry), sources()).orThrow().changes().stream()
                .map(FileChange::after)
                .toList();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.2"})
    void excludedSubRecipeIsNotRun() {
        assertThat(run("org.openrewrite.java.RemoveUnusedImports"))
                .singleElement()
                .asString()
                .contains("import java.util.Map;", "package com.fresh;")
                .doesNotContain("== true");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.2"})
    void nestedSubRecipeIsExcludedAndPreconditionsStillApply() {
        assertThat(run("org.openrewrite.java.ChangePackage"))
                .singleElement()
                .asString()
                .contains("package com.old;")
                .doesNotContain("== true", "import java.util.Map;", "class B");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.2"})
    void excludedCompositeTakesItsSubRecipesWithIt() {
        assertThat(run("test.Inner"))
                .singleElement()
                .asString()
                .contains("package com.old;", "== true")
                .doesNotContain("import java.util.Map;");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.2"})
    void namingWhatAnExcludedCompositeContainsIsAccepted() {
        assertThat(run("test.Inner", "org.openrewrite.java.ChangePackage"))
                .singleElement()
                .asString()
                .contains("package com.old;");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.3"})
    void emptyNameFailsTheRun() {
        assertThatThrownBy(() -> run("")).hasMessageContaining("cannot exclude ''");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.2"})
    void exclusionDoesNotOutliveTheRun() {
        run("org.openrewrite.java.ChangePackage");

        assertThat(run()).singleElement().asString().contains("package com.fresh;");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.3"})
    void nameThatIsNotASubRecipeFailsTheRun() {
        assertThatThrownBy(() -> run("org.openrewrite.java.OrderImports"))
                .hasMessageContaining("cannot exclude 'org.openrewrite.java.OrderImports'");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0008.3"})
    void subRecipeOfAJavaCompositeCannotBeExcluded() {
        Recipe part = engineRecipe("org.openrewrite.java.RemoveUnusedImports");
        Recipe composite = new Recipe() {
            @Override
            public String getDisplayName() {
                return "Java composite";
            }

            @Override
            public String getDescription() {
                return "Java composite.";
            }

            @Override
            public List<Recipe> getRecipeList() {
                return List.of(part);
            }
        };

        assertThatThrownBy(() -> SubRecipeExclusion.apply(composite, List.of(part.getName())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not defined in a recipe file");
    }

    private static Recipe engineRecipe(String name) {
        return new RecipeActivator(new EnvironmentProvider()).activate(new RecipeEntry(name));
    }
}
