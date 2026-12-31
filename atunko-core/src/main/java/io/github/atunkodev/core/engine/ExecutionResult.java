package io.github.atunkodev.core.engine;

import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.List;

/**
 * Outcome of running one or more recipes over a project.
 *
 * @param changes net change per file
 * @param failures recipes that could not be run or failed on a file; they contributed nothing to {@code changes}
 * @param warnings what the recipes warned about, each with the recipe, the file and the reason
 */
public record ExecutionResult(List<FileChange> changes, List<RecipeFailure> failures, List<String> warnings) {

    public ExecutionResult {
        changes = List.copyOf(changes);
        failures = List.copyOf(failures);
        warnings = List.copyOf(warnings);
    }

    public ExecutionResult(List<FileChange> changes) {
        this(changes, List.of(), List.of());
    }

    /** This result with further warnings, listed first. */
    public ExecutionResult withWarnings(List<String> more) {
        List<String> all = new ArrayList<>(more);
        all.addAll(warnings);
        return new ExecutionResult(changes, failures, all);
    }

    /**
     * This result, for callers that treat any failed recipe as a failed run.
     *
     * @throws RecipeExecutionException when at least one recipe failed
     */
    @Requirements({"atunko:CORE_0024.6"})
    public ExecutionResult orThrow() {
        if (!failures.isEmpty()) {
            throw new RecipeExecutionException(failures, warnings);
        }
        return this;
    }
}
