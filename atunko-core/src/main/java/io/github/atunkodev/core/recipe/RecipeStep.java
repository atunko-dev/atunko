package io.github.atunkodev.core.recipe;

import io.github.atunkodev.core.config.RecipeEntry;
import java.util.Set;

/**
 * One step of a flattened run.
 *
 * @param id what the step does: two steps with the same id do the same
 * @param entry what to run; its {@link RecipeEntry#step()} is set when this is a part of a composite
 * @param name name of the recipe that runs
 */
public record RecipeStep(String id, RecipeEntry entry, String name, String displayName, Set<String> tags) {}
