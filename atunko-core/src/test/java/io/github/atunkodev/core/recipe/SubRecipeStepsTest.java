package io.github.atunkodev.core.recipe;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.config.RunConfig;
import io.github.atunkodev.core.config.RunConfigService;
import io.github.atunkodev.core.engine.ExecutionResult;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.java.JavaParser;

class SubRecipeStepsTest {

    private static final String RECIPES = """
        type: specs.openrewrite.org/v1beta/recipe
        name: test.Outer
        displayName: Outer
        description: Outer.
        recipeList:
          - test.Inner
          - org.openrewrite.java.ChangePackage:
              oldPackageName: com.other
              newPackageName: com.unused
        ---
        type: specs.openrewrite.org/v1beta/recipe
        name: test.Inner
        displayName: Inner
        description: Inner.
        preconditions:
          - org.openrewrite.java.search.FindTypes:
              fullyQualifiedTypeName: java.util.ArrayList
        recipeList:
          - org.openrewrite.java.ChangePackage:
              oldPackageName: com.old
              newPackageName: com.fresh
        """;

    private static final String WITH_LIST = """
        package com.old;

        import java.util.ArrayList;

        class A {
            ArrayList<String> names;
        }
        """;

    private static final String WITHOUT_LIST = """
        package com.old;

        class B {}
        """;

    private static RecipeExecutionEngine engine;

    @BeforeAll
    static void loadRecipes(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("rewrite.yml"), RECIPES);
        EnvironmentProvider provider = new EnvironmentProvider(List.of(), List.of(file));
        provider.get();
        engine = new RecipeExecutionEngine(provider);
    }

    private static List<RecipeStep> steps() {
        return engine.flatten(List.of(new RecipeEntry("test.Outer")));
    }

    private static ExecutionResult run(RecipeStep step) {
        List<SourceFile> sources = JavaParser.fromJavaVersion()
                .build()
                .parse(new InMemoryExecutionContext(), WITH_LIST, WITHOUT_LIST)
                .toList();
        return engine.execute(List.of(step.entry()), sources).orThrow();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0032"})
    void sameRecipeConfiguredDifferentlyIsTwoSteps() {
        assertThat(steps())
                .extracting(RecipeStep::name)
                .containsExactly("org.openrewrite.java.ChangePackage", "org.openrewrite.java.ChangePackage");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0032"})
    void stepRunsWithTheOptionsAndPreconditionsOfItsComposite() {
        ExecutionResult result = run(steps().get(0));

        assertThat(result.changes()).singleElement().satisfies(change -> {
            assertThat(change.after()).contains("package com.fresh;", "class A");
            assertThat(change.recipeNames()).containsExactly("test.Outer > org.openrewrite.java.ChangePackage");
        });
        assertThat(run(steps().get(1)).changes()).extracting(FileChange::after).isEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0032"})
    void stepsLeaveOutExclusionsAndAreListedOnce() {
        RecipeEntry excluding = new RecipeEntry("test.Outer", null, List.of("test.Inner"));

        assertThat(engine.flatten(List.of(excluding, excluding))).hasSize(1);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0032"})
    void optionValuesThatReadAlikeStayTwoSteps() {
        List<RecipeEntry> entries = List.of(findAndReplace("a, replace=b", "c"), findAndReplace("a", "b, replace=c"));

        assertThat(engine.flatten(entries)).hasSize(2);
    }

    private static RecipeEntry findAndReplace(String find, String replace) {
        return new RecipeEntry("org.openrewrite.text.FindAndReplace", Map.of("find", find, "replace", replace), null);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0032"})
    void stepIsNotSavedWithAConfiguration(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("run.yaml");

        new RunConfigService().save(new RunConfig(List.of(steps().get(0).entry())), file);

        assertThat(Files.readString(file)).doesNotContain("step");
        assertThat(new RunConfigService().load(file).recipes()).containsExactly(new RecipeEntry("test.Outer"));
    }
}
