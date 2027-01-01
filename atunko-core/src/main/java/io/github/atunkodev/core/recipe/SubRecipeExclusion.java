package io.github.atunkodev.core.recipe;

import io.github.reqstool.annotations.Requirements;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.openrewrite.Recipe;
import org.openrewrite.config.DeclarativeRecipe;

/**
 * Leaves sub-recipes out of a composite recipe. Only composites from recipe files can be rebuilt without them; one
 * written in Java decides in its own code what it runs, so excluding something inside it is refused.
 */
@Requirements({"atunko:CORE_0008.2"})
final class SubRecipeExclusion {

    private final Set<String> excluded;
    private final Set<String> removed = new LinkedHashSet<>();

    private SubRecipeExclusion(Set<String> excluded) {
        this.excluded = excluded;
    }

    /**
     * @return the recipe without the excluded sub-recipes; the recipe itself when there is nothing to exclude
     * @throws IllegalArgumentException when a name is not a sub-recipe, or cannot be left out
     */
    static Recipe apply(Recipe recipe, @Nullable List<String> exclude) {
        if (exclude == null || exclude.isEmpty()) {
            return recipe;
        }
        SubRecipeExclusion exclusion = new SubRecipeExclusion(new LinkedHashSet<>(exclude));
        Recipe result = exclusion.prune(recipe);
        // Running it anyway would apply exactly what the configuration says not to.
        List<String> unmatched = exclusion.excluded.stream()
                .filter(name -> !exclusion.removed.contains(name))
                .toList();
        if (!unmatched.isEmpty()) {
            throw new IllegalArgumentException("cannot exclude '" + String.join("', '", unmatched)
                    + "': not a sub-recipe of " + recipe.getName() + " that can be left out");
        }
        return result;
    }

    private Recipe prune(Recipe recipe) {
        if (!(recipe instanceof DeclarativeRecipe declarative)) {
            requireNothingExcludedBelow(recipe);
            return recipe;
        }
        List<Recipe> children = children(declarative);
        List<Recipe> kept = new ArrayList<>(children.size());
        boolean changed = false;
        for (Recipe child : children) {
            if (excluded.contains(child.getName())) {
                removed.add(child.getName());
                // What goes with it is excluded too, so naming that as well is not a mistake.
                markRemovedBelow(child);
                changed = true;
                continue;
            }
            Recipe pruned = prune(child);
            changed |= pruned != child;
            kept.add(pruned);
        }
        return changed ? copy(declarative, kept) : declarative;
    }

    private void markRemovedBelow(Recipe recipe) {
        for (Recipe child : recipe.getRecipeList()) {
            Recipe declared = child instanceof Recipe.DelegatingRecipe wrapper ? wrapper.getDelegate() : child;
            if (excluded.contains(declared.getName())) {
                removed.add(declared.getName());
            }
            markRemovedBelow(declared);
        }
    }

    private void requireNothingExcludedBelow(Recipe recipe) {
        for (Recipe child : recipe.getRecipeList()) {
            if (excluded.contains(child.getName())) {
                throw new IllegalArgumentException("cannot exclude " + child.getName() + ": " + recipe.getName()
                        + " is not defined in a recipe file, so what it runs cannot be changed");
            }
            requireNothingExcludedBelow(child);
        }
    }

    /** The sub-recipes as declared, without what OpenRewrite adds to apply the preconditions. */
    private static List<Recipe> children(DeclarativeRecipe recipe) {
        List<Recipe> list = recipe.getRecipeList();
        if (recipe.getPreconditions().isEmpty()) {
            return list;
        }
        // The first entry evaluates the preconditions, the others are wrapped to obey its answer.
        return list.stream()
                .skip(1)
                .map(child -> ((Recipe.DelegatingRecipe) child).getDelegate())
                .toList();
    }

    /** A new recipe, because the original is shared with other runs. */
    private static DeclarativeRecipe copy(DeclarativeRecipe source, List<Recipe> recipeList) {
        DeclarativeRecipe copy = new DeclarativeRecipe(
                source.getName(),
                source.getDisplayName(),
                source.getDescription(),
                source.getTags(),
                source.getEstimatedEffortPerOccurrence(),
                Objects.requireNonNullElse(source.getDescriptor().getSource(), URI.create("atunko:exclude")),
                source.causesAnotherCycle(),
                source.getMaintainers());
        copy.setRecipeList(recipeList);
        copy.setPreconditions(source.getPreconditions());
        return copy;
    }
}
