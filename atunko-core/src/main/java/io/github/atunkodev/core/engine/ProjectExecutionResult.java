package io.github.atunkodev.core.engine;

import io.github.atunkodev.core.project.ProjectEntry;
import io.github.reqstool.annotations.Requirements;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The outcome of executing a recipe against a single project. */
@Requirements({"atunko:CORE_0011.1"})
public record ProjectExecutionResult(
        ProjectEntry entry,
        @Nullable ExecutionResult result,
        @Nullable Throwable failure) {

    /** What the recipes warned about, whether or not the run on this project failed. */
    public List<String> warnings() {
        if (failure instanceof RecipeExecutionException failed) {
            return failed.warnings();
        }
        return result != null ? result.warnings() : List.of();
    }

    public boolean succeeded() {
        return failure == null;
    }
}
