package io.github.atunkodev.core.recipe;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.reqstool.annotations.Requirements;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openrewrite.Recipe;
import org.openrewrite.RecipeException;
import org.openrewrite.Validated;
import org.openrewrite.config.DeclarativeRecipe;
import org.openrewrite.config.OptionDescriptor;
import org.openrewrite.internal.RecipeLoader;

/** Creates a runnable recipe from its name and configured options, rejecting configurations that cannot work. */
public class RecipeActivator {

    private final EnvironmentProvider environmentProvider;

    public RecipeActivator(EnvironmentProvider environmentProvider) {
        this.environmentProvider = environmentProvider;
    }

    /** Fingerprint of the module file the recipes come from. */
    public List<String> loadWarnings() {
        return environmentProvider.loadWarnings();
    }

    public String recipeFilesFingerprint() {
        return environmentProvider.recipeFilesFingerprint();
    }

    public String moduleFingerprint() {
        return environmentProvider.moduleFingerprint();
    }

    /**
     * Creates the recipe the entry names, applies the entry's options to it and leaves out its excluded sub-recipes.
     *
     * @throws IllegalArgumentException when an option is unknown, missing or has an unusable value, or a sub-recipe
     *     cannot be excluded
     * @throws RuntimeException when no recipe has the given name
     */
    @Requirements({"atunko:CORE_0024.4", "atunko:CORE_0024.5"})
    public Recipe activate(RecipeEntry entry) {
        Recipe recipe = find(entry.name());
        List<OptionDescriptor> declared = recipe.getDescriptor().getOptions();
        Map<String, Object> options = entry.options() == null ? Map.of() : entry.options();
        rejectUnknown(options.keySet(), declared);
        if (!options.isEmpty()) {
            recipe = bind(recipe, splitLists(options, declared));
        }
        validate(recipe, options, declared);
        // After validating: the copy that excluding creates no longer knows what was wrong with the recipe file.
        Recipe pruned = SubRecipeExclusion.apply(recipe, entry.exclude());
        return entry.step() == null ? pruned : SubRecipeSteps.only(pruned, entry.step());
    }

    /**
     * The steps of every entry in order, each recipe once: steps that do the same are only listed the first time.
     *
     * @param entries whole recipes, without {@link RecipeEntry#step()}
     * @throws RuntimeException when an entry cannot be activated, as by {@link #activate}
     */
    @Requirements({"atunko:CORE_0032"})
    public List<RecipeStep> flatten(List<RecipeEntry> entries) {
        Map<String, RecipeStep> steps = new LinkedHashMap<>();
        for (RecipeEntry entry : entries) {
            SubRecipeSteps.of(entry, activate(entry)).forEach(step -> steps.putIfAbsent(step.id(), step));
        }
        return List.copyOf(steps.values());
    }

    @Requirements({"atunko:CORE_0027.2"})
    private Recipe find(String recipeName) {
        try {
            return environmentProvider.get().activateRecipes(recipeName);
        } catch (RecipeException e) {
            throw new RecipeException(e.getMessage() + ". " + RecipeModulesConfig.missingRecipeHint(), e);
        }
    }

    private static void rejectUnknown(Set<String> given, List<OptionDescriptor> declared) {
        Set<String> known = declared.stream().map(OptionDescriptor::getName).collect(Collectors.toSet());
        String unknown = given.stream().filter(o -> !known.contains(o)).sorted().collect(Collectors.joining(", "));
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("unknown option " + unknown);
        }
    }

    /** A list option given as text, from a command line or a hand-written file, becomes a list. */
    private static Map<String, Object> splitLists(Map<String, Object> options, List<OptionDescriptor> declared) {
        Map<String, Object> result = new LinkedHashMap<>(options);
        for (OptionDescriptor option : declared) {
            if (OptionValues.isListType(option.getType()) && result.get(option.getName()) instanceof String text) {
                result.put(option.getName(), OptionValues.splitList(text));
            }
        }
        return result;
    }

    private static Recipe bind(Recipe recipe, Map<String, Object> options) {
        try {
            // The recipe's own class loader, so that recipes from user-supplied jars can be created again.
            return new RecipeLoader(recipe.getClass().getClassLoader()).load(recipe.getClass(), options);
        } catch (IllegalArgumentException e) {
            // Jackson appends the source location on a second line, which says nothing useful here.
            String reason = String.valueOf(e.getMessage()).lines().findFirst().orElse("");
            throw new IllegalArgumentException("invalid option value: " + reason, e);
        }
    }

    /**
     * Some recipes fail their own validation although they declare nothing as required, and run fine. A failed
     * validation therefore only counts when it can be traced to the configuration: a required option without a value,
     * an option the user set, or a sub-recipe in a recipe file.
     */
    private static void validate(Recipe recipe, Map<String, Object> options, List<OptionDescriptor> declared) {
        String problem = validationProblem(recipe);
        if (problem == null) {
            return;
        }
        String missing = declared.stream()
                .filter(OptionDescriptor::isRequired)
                .map(OptionDescriptor::getName)
                .filter(name -> options.get(name) == null)
                .collect(Collectors.joining(", "));
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("missing required option " + missing);
        }
        if (!options.isEmpty() || recipe instanceof DeclarativeRecipe) {
            throw new IllegalArgumentException(problem);
        }
    }

    /** What the recipe's own validation complains about, or {@code null} when it is satisfied. */
    private static String validationProblem(Recipe recipe) {
        try {
            String failures = recipe.validateAll().stream()
                    .flatMap(v -> v.failures().stream())
                    .map(RecipeActivator::describe)
                    .collect(Collectors.joining("; "));
            return failures.isEmpty() ? null : failures;
        } catch (RuntimeException e) {
            // Several recipes dereference unset options in validate().
            return "validation failed: " + e;
        }
    }

    private static String describe(Validated.Invalid<?> failure) {
        return failure.getProperty() + " " + failure.getMessage();
    }
}
