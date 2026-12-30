package io.github.atunkodev.core.engine;

import io.github.reqstool.annotations.Requirements;
import java.util.List;

/**
 * Outcome of running one or more recipes over a project.
 *
 * @param changes net change per file
 * @param failures recipes that could not be run or failed on a file; they contributed nothing to {@code changes}
 */
public record ExecutionResult(List<FileChange> changes, List<RecipeFailure> failures) {

    public ExecutionResult {
        changes = List.copyOf(changes);
        failures = List.copyOf(failures);
    }

    public ExecutionResult(List<FileChange> changes) {
        this(changes, List.of());
    }

    /**
     * This result, for callers that treat any failed recipe as a failed run.
     *
     * @throws RecipeExecutionException when at least one recipe failed
     */
    @Requirements({"atunko:CORE_0024.6"})
    public ExecutionResult orThrow() {
        if (!failures.isEmpty()) {
            throw new RecipeExecutionException(failures);
        }
        return this;
    }
}
