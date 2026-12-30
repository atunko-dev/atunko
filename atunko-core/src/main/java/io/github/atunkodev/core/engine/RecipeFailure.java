package io.github.atunkodev.core.engine;

/** A recipe that could not be run or that failed on a file, and why. */
public record RecipeFailure(String recipeName, String message) {}
