package io.github.atunkodev.core.engine;

/** A recipe that could not be run, and why. */
public record RecipeFailure(String recipeName, String message) {}
