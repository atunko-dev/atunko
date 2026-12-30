package io.github.atunkodev.core.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Thrown where a run counts as failed as soon as one of its recipes could not be run. */
public class RecipeExecutionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ArrayList<String> warnings;

    public RecipeExecutionException(String message) {
        this(message, List.of());
    }

    public RecipeExecutionException(String message, List<String> warnings) {
        super(message);
        this.warnings = new ArrayList<>(warnings);
    }

    public RecipeExecutionException(List<RecipeFailure> failures, List<String> warnings) {
        this(
                failures.stream().map(f -> f.recipeName() + ": " + f.message()).collect(Collectors.joining("\n")),
                warnings);
    }

    /** What the recipes of the failed run warned about. */
    public List<String> warnings() {
        return List.copyOf(warnings);
    }
}
