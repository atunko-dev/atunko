package io.github.atunkodev.core.engine;

import io.github.atunkodev.core.recipe.EnvironmentProvider;
import io.github.atunkodev.core.recipe.RecipeModulesConfig;
import io.github.reqstool.annotations.Requirements;
import java.util.List;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.RecipeException;
import org.openrewrite.RecipeRun;
import org.openrewrite.Result;
import org.openrewrite.SourceFile;
// No public factory for LargeSourceSet exists in OpenRewrite 8.x — InMemoryLargeSourceSet is the only option
import org.openrewrite.internal.InMemoryLargeSourceSet;

public class RecipeExecutionEngine {

    private final EnvironmentProvider environmentProvider;

    public RecipeExecutionEngine() {
        this(new EnvironmentProvider());
    }

    public RecipeExecutionEngine(EnvironmentProvider environmentProvider) {
        this.environmentProvider = environmentProvider;
    }

    @Requirements({"atunko:CORE_0003"})
    public ExecutionResult execute(String recipeName, List<SourceFile> sources) {
        Recipe recipe = activate(recipeName);
        RecipeRun run = recipe.run(new InMemoryLargeSourceSet(sources), new InMemoryExecutionContext());

        List<FileChange> changes = run.getChangeset().getAllResults().stream()
                .filter(result -> result.getBefore() != null || result.getAfter() != null)
                .map(this::toFileChange)
                .toList();

        return new ExecutionResult(changes);
    }

    @Requirements({"atunko:CORE_0027.2"})
    private Recipe activate(String recipeName) {
        try {
            return environmentProvider.get().activateRecipes(recipeName);
        } catch (RecipeException e) {
            throw new RecipeException(e.getMessage() + ". " + RecipeModulesConfig.missingRecipeHint(), e);
        }
    }

    private FileChange toFileChange(Result result) {
        SourceFile before = result.getBefore();
        SourceFile after = result.getAfter();
        return new FileChange(
                after != null ? after.getSourcePath() : before.getSourcePath(),
                before != null ? before.printAll() : null,
                after != null ? after.printAll() : null);
    }
}
