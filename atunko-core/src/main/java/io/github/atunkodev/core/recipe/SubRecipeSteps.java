package io.github.atunkodev.core.recipe;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import org.openrewrite.Recipe;
import org.openrewrite.config.DeclarativeRecipe;

/**
 * Takes a composite apart into steps that each still run as they do inside it: with the options the composite gives
 * them and under its preconditions. As with exclusions, only composites from recipe files can be rebuilt; one written
 * in Java stays a single step.
 */
@Requirements({"atunko:CORE_0032"})
final class SubRecipeSteps {

    private SubRecipeSteps() {}

    /** The composite reduced to the one branch that leads to the part at {@code path}. */
    static Recipe only(Recipe recipe, List<Integer> path) {
        if (path.isEmpty()) {
            return recipe;
        }
        if (!(recipe instanceof DeclarativeRecipe declarative)) {
            throw new IllegalArgumentException(recipe.getName() + " is not defined in a recipe file");
        }
        Recipe child = SubRecipeExclusion.children(declarative).get(path.get(0));
        return SubRecipeExclusion.copy(declarative, List.of(only(child, path.subList(1, path.size()))));
    }

    /** The steps of an activated recipe, in the order the composite runs them. */
    static List<RecipeStep> of(RecipeEntry entry, Recipe recipe) {
        List<RecipeStep> steps = new ArrayList<>();
        collect(entry, recipe, List.of(), "", steps);
        return steps;
    }

    private static void collect(
            RecipeEntry entry, Recipe recipe, List<Integer> path, String conditions, List<RecipeStep> steps) {
        if (recipe instanceof DeclarativeRecipe declarative) {
            List<Recipe> children = SubRecipeExclusion.children(declarative);
            if (!children.isEmpty()) {
                String inherited = conditions
                        + declarative.getPreconditions().stream()
                                .map(p -> " if " + describe(p))
                                .collect(Collectors.joining());
                for (int i = 0; i < children.size(); i++) {
                    List<Integer> childPath = new ArrayList<>(path);
                    childPath.add(i);
                    collect(entry, children.get(i), List.copyOf(childPath), inherited, steps);
                }
                return;
            }
        }
        RecipeEntry step =
                path.isEmpty() ? entry : new RecipeEntry(entry.name(), entry.options(), entry.exclude(), path);
        steps.add(new RecipeStep(
                describe(recipe) + conditions, step, recipe.getName(), recipe.getInstanceName(), recipe.getTags()));
    }

    /** The recipe's name and everything configured in it. */
    private static String describe(Recipe recipe) {
        String options = recipe.getDescriptor().getOptions().stream()
                .filter(o -> o.getValue() != null)
                .map(o -> o.getName() + "=" + literal(o.getValue()))
                .collect(Collectors.joining(", "));
        String parts =
                recipe.getRecipeList().stream().map(SubRecipeSteps::describe).collect(Collectors.joining(", "));
        return recipe.getName()
                + (options.isEmpty() ? "" : "(" + options + ")")
                + (parts.isEmpty() ? "" : "[" + parts + "]");
    }

    /** Quoted, so that no value can pass for the separators around it. */
    private static String literal(Object value) {
        if (value instanceof Collection<?> values) {
            return values.stream().map(SubRecipeSteps::literal).collect(Collectors.joining(", ", "[", "]"));
        }
        return '"' + String.valueOf(value).replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
