package io.github.atunkodev.core.engine;

import java.util.List;
import java.util.stream.Collectors;

/** Thrown where a run counts as failed as soon as one of its recipes could not be run. */
public class RecipeExecutionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RecipeExecutionException(String message) {
        super(message);
    }

    public RecipeExecutionException(List<RecipeFailure> failures) {
        super(failures.stream().map(f -> f.recipeName() + ": " + f.message()).collect(Collectors.joining("\n")));
    }
}
