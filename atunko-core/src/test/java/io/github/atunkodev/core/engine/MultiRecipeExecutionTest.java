package io.github.atunkodev.core.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.recipe.EnvironmentProvider;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Parser;
import org.openrewrite.SourceFile;
import org.openrewrite.java.JavaParser;

class MultiRecipeExecutionTest {

    private static final RecipeEntry UNUSED_IMPORTS = new RecipeEntry("org.openrewrite.java.RemoveUnusedImports");
    private static final RecipeEntry SIMPLIFY_BOOLEANS =
            new RecipeEntry("io.github.atunkodev.core.testrecipes.SimplifyBooleans");

    private static final String SOURCE = """
        package com.ex;

        import java.util.ArrayList;
        import java.util.Map;

        class A {
            ArrayList<String> names;

            boolean same(boolean b) {
                return b == true;
            }
        }
        """;

    // Scanning the catalogue takes seconds, so the tests share one environment.
    private static final RecipeExecutionEngine ENGINE = new RecipeExecutionEngine(new EnvironmentProvider());

    @TempDir
    Path projectDir;

    private static RecipeEntry recipe(String name, Map<String, Object> options) {
        return new RecipeEntry(name, options, null);
    }

    private static RecipeEntry changeType(String from, String to) {
        return recipe(
                "org.openrewrite.java.ChangeType",
                Map.of("oldFullyQualifiedTypeName", from, "newFullyQualifiedTypeName", to));
    }

    private static RecipeEntry rename(String from, String to) {
        return recipe("org.openrewrite.RenameFile", Map.of("fileMatcher", from, "fileName", to));
    }

    /** Writes the files below the project directory and parses them. */
    private List<SourceFile> project(Map<String, String> files) throws IOException {
        List<Parser.Input> inputs = new ArrayList<>();
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path target = projectDir.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue());
            inputs.add(Parser.Input.fromString(Path.of(file.getKey()), file.getValue()));
        }
        return JavaParser.fromJavaVersion()
                .build()
                .parseInputs(inputs, null, new InMemoryExecutionContext())
                .toList();
    }

    private void apply(ExecutionResult result) {
        new ChangeApplier().apply(projectDir, result.orThrow().changes());
    }

    private List<String> filesOnDisk() throws IOException {
        try (Stream<Path> walk = Files.walk(projectDir)) {
            return walk.filter(Files::isRegularFile)
                    .map(p -> projectDir.relativize(p).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024"})
    void twoRecipesOnOneFileYieldOneChangeWithBothEffects() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));

        ExecutionResult result = ENGINE.execute(List.of(UNUSED_IMPORTS, SIMPLIFY_BOOLEANS), sources);

        assertThat(result.failures()).isEmpty();
        assertThat(result.changes()).singleElement().satisfies(change -> {
            assertThat(change.path()).isEqualTo(Path.of("src/A.java"));
            assertThat(change.previousPath()).isNull();
            assertThat(change.before()).isEqualTo(SOURCE);
            assertThat(change.after()).doesNotContain("java.util.Map").contains("return b;");
            assertThat(change.recipeNames()).containsExactly(UNUSED_IMPORTS.name(), SIMPLIFY_BOOLEANS.name());
        });
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.2"})
    void aRecipeSeesTheOutputOfTheOneBefore() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));

        ExecutionResult result = ENGINE.execute(
                List.of(
                        changeType("java.util.ArrayList", "java.util.LinkedList"),
                        changeType("java.util.LinkedList", "java.util.Vector")),
                sources);

        assertThat(result.changes())
                .singleElement()
                .satisfies(change -> assertThat(change.after()).contains("Vector<String>"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.2"})
    void aChangeUndoneByALaterRecipeIsNotReported() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));

        ExecutionResult result = ENGINE.execute(
                List.of(
                        changeType("java.util.ArrayList", "java.util.LinkedList"),
                        changeType("java.util.LinkedList", "java.util.ArrayList")),
                sources);

        assertThat(result.orThrow().changes()).isEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.2"})
    void theSourcesPassedInAreNotModified() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));
        List<SourceFile> snapshot = List.copyOf(sources);

        ENGINE.execute(List.of(UNUSED_IMPORTS), sources);

        assertThat(sources).isEqualTo(snapshot);
        assertThat(sources.getFirst().printAll()).isEqualTo(SOURCE);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.3"})
    void aFileRenamedAndEditedIsMoved() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));

        ExecutionResult result = ENGINE.execute(List.of(rename("**/A.java", "B.java"), UNUSED_IMPORTS), sources);
        apply(result);

        assertThat(result.changes())
                .singleElement()
                .satisfies(change -> assertThat(change.previousPath()).isEqualTo(Path.of("src/A.java")));
        assertThat(filesOnDisk()).containsExactly("src/B.java");
        assertThat(projectDir.resolve("src/B.java")).content().doesNotContain("java.util.Map");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.3"})
    void aFileThatIsOnlyRenamedIsMoved() throws IOException {
        apply(ENGINE.execute(List.of(rename("**/A.java", "B.java")), project(Map.of("src/A.java", SOURCE))));

        assertThat(filesOnDisk()).containsExactly("src/B.java");
        assertThat(projectDir.resolve("src/B.java")).hasContent(SOURCE);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.3"})
    void filesThatSwapNamesKeepTheirContent() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", "class A {}\n", "src/B.java", "class B {}\n"));

        apply(ENGINE.execute(
                List.of(rename("**/A.java", "T.java"), rename("**/B.java", "A.java"), rename("**/T.java", "B.java")),
                sources));

        assertThat(filesOnDisk()).containsExactly("src/A.java", "src/B.java");
        assertThat(projectDir.resolve("src/A.java")).hasContent("class B {}\n");
        assertThat(projectDir.resolve("src/B.java")).hasContent("class A {}\n");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.3"})
    void aFileEditedThenDeletedIsDeletedFromItsOriginalPath() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE, "src/K.java", "class K {}\n"));

        ExecutionResult result = ENGINE.execute(
                List.of(
                        rename("**/A.java", "B.java"),
                        recipe("org.openrewrite.DeleteSourceFiles", Map.of("filePattern", "**/B.java"))),
                sources);
        apply(result);

        assertThat(result.changes()).singleElement().satisfies(change -> {
            assertThat(change.path()).isEqualTo(Path.of("src/A.java"));
            assertThat(change.after()).isNull();
        });
        assertThat(filesOnDisk()).containsExactly("src/K.java");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.3"})
    void aCreatedFileIsWrittenUnlessALaterRecipeDeletesIt() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));
        RecipeEntry create = recipe(
                "org.openrewrite.text.CreateTextFile",
                Map.of("relativeFileName", "notes/new.txt", "fileContents", "hello"));

        ExecutionResult createdAndDeleted = ENGINE.execute(
                List.of(create, recipe("org.openrewrite.DeleteSourceFiles", Map.of("filePattern", "**/new.txt"))),
                sources);
        assertThat(createdAndDeleted.orThrow().changes()).isEmpty();

        apply(ENGINE.execute(List.of(create), sources));
        assertThat(projectDir.resolve("notes/new.txt")).hasContent("hello");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.6"})
    void aFailingRecipeDoesNotStopTheOthers() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));

        ExecutionResult result = ENGINE.execute(
                List.of(UNUSED_IMPORTS, new RecipeEntry("org.openrewrite.java.ChangeType"), SIMPLIFY_BOOLEANS),
                sources);

        assertThat(result.changes())
                .singleElement()
                .satisfies(change -> assertThat(change.recipeNames())
                        .containsExactly(UNUSED_IMPORTS.name(), SIMPLIFY_BOOLEANS.name()));
        assertThat(result.failures()).singleElement().satisfies(failure -> {
            assertThat(failure.recipeName()).isEqualTo("org.openrewrite.java.ChangeType");
            assertThat(failure.message()).contains("oldFullyQualifiedTypeName", "newFullyQualifiedTypeName");
        });
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.8"})
    void aRecipeThatFailsOnOneFileChangesNoFile() throws IOException {
        List<SourceFile> sources =
                project(Map.of("src/A.java", SOURCE, "src/Bad.java", "class Bad {}\n", "src/C.java", "class C {}\n"));

        ExecutionResult result = ENGINE.execute(List.of(testRecipe("FailsOnSomeFiles"), UNUSED_IMPORTS), sources);
        new ChangeApplier().apply(projectDir, result.changes());

        assertThat(result.failures()).singleElement().satisfies(failure -> {
            assertThat(failure.recipeName())
                    .isEqualTo(testRecipe("FailsOnSomeFiles").name());
            assertThat(failure.message()).contains("src/Bad.java", "cannot handle Bad");
        });
        assertThat(result.changes())
                .singleElement()
                .satisfies(change -> assertThat(change.recipeNames()).containsExactly(UNUSED_IMPORTS.name()));
        assertThat(projectDir.resolve("src/Bad.java")).hasContent("class Bad {}\n");
        assertThat(projectDir.resolve("src/C.java")).hasContent("class C {}\n");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.8"})
    void aRecipeThatFailsWhileScanningIsReported() throws IOException {
        ExecutionResult result = ENGINE.execute(
                List.of(testRecipe("FailsWhileScanning")),
                project(Map.of("src/A.java", SOURCE, "src/B.java", "class B {}\n")));

        assertThat(result.changes()).isEmpty();
        assertThat(result.failures())
                .singleElement()
                .satisfies(failure -> assertThat(failure.message())
                        .containsPattern("src/[AB]\\.java: .*cannot scan \\(and 1 more file\\)"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.8"})
    void warningsOfARecipeAreNotWrittenIntoFiles() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE));

        assertThat(ENGINE.execute(List.of(testRecipe("WarnsInFiles")), sources)
                        .orThrow()
                        .changes())
                .isEmpty();
        assertThat(ENGINE.execute(List.of(testRecipe("WarnsInFiles"), UNUSED_IMPORTS), sources)
                        .orThrow()
                        .changes())
                .singleElement()
                .satisfies(change -> assertThat(change.after()).doesNotContain("~~"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.8"})
    void searchResultsAreStillShown() throws IOException {
        ExecutionResult result = ENGINE.execute(
                List.of(recipe(
                        "org.openrewrite.java.search.FindTypes",
                        Map.of("fullyQualifiedTypeName", "java.util.ArrayList"))),
                project(Map.of("src/A.java", SOURCE)));

        assertThat(result.orThrow().changes())
                .singleElement()
                .satisfies(change -> assertThat(change.after()).contains("/*~~>*/ArrayList<String>"));
    }

    private static RecipeEntry testRecipe(String className) {
        return new RecipeEntry("io.github.atunkodev.core.testrecipes." + className);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void warningsNameTheRecipeTheFilesAndTheReasonOnce() throws IOException {
        List<SourceFile> sources = project(Map.of("src/A.java", SOURCE, "src/B.java", "class B {}\n"));

        ExecutionResult result = ENGINE.execute(List.of(testRecipe("WarnsInFiles"), UNUSED_IMPORTS), sources);

        assertThat(result.failures()).isEmpty();
        assertThat(result.warnings())
                .singleElement()
                .asString()
                .matches(
                        "io\\.github\\.atunkodev\\.core\\.testrecipes\\.WarnsInFiles: src/[AB]\\.java and 1 more file: "
                                + "repository unreachable");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void aFailedRecipeKeepsItsWarnings() throws IOException {
        ExecutionResult result = ENGINE.execute(
                List.of(testRecipe("WarnsThenFails")),
                project(Map.of("src/A.java", "class A {}\n", "src/Bad.java", "class Bad {}\n")));

        assertThat(result.changes()).isEmpty();
        assertThatThrownBy(result::orThrow)
                .isInstanceOfSatisfying(
                        RecipeExecutionException.class,
                        failed -> assertThat(failed.warnings())
                                .singleElement()
                                .asString()
                                .contains("src/A.java: repository unreachable"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void theSameWarningFromALaterRecipeIsNotTakenForAnExistingOne() throws IOException {
        ExecutionResult result = ENGINE.execute(
                List.of(testRecipe("WarnsInFiles"), testRecipe("WarnsOnClasses")),
                project(Map.of("src/A.java", "class A {}\n")));

        assertThat(result.warnings()).hasSize(2);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void aRunWithoutProblemsHasNoWarnings() throws IOException {
        assertThat(ENGINE.execute(List.of(UNUSED_IMPORTS), project(Map.of("src/A.java", SOURCE)))
                        .warnings())
                .isEmpty();
    }
}
