package io.github.atunkodev.core.engine;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.recipe.EnvironmentProvider;
import io.github.atunkodev.core.recipe.RecipeActivator;
import io.github.atunkodev.core.recipe.RecipeStep;
import io.github.reqstool.annotations.Requirements;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.RecipeRun;
import org.openrewrite.Result;
import org.openrewrite.SourceFile;
import org.openrewrite.internal.InMemoryLargeSourceSet;
import org.openrewrite.quark.Quark;
// No public factory for LargeSourceSet exists in OpenRewrite 8.x — InMemoryLargeSourceSet is the only option

public class RecipeExecutionEngine {

    private final RecipeActivator activator;

    public RecipeExecutionEngine() {
        this(new EnvironmentProvider());
    }

    public RecipeExecutionEngine(EnvironmentProvider environmentProvider) {
        this.activator = new RecipeActivator(environmentProvider);
    }

    /** Fingerprint of the recipe module file this engine loaded; empty when there was none. */
    @Requirements({"atunko:CORE_0027.3"})
    public List<String> loadWarnings() {
        return activator.loadWarnings();
    }

    public String recipeFilesFingerprint() {
        return activator.recipeFilesFingerprint();
    }

    public String moduleFingerprint() {
        return activator.moduleFingerprint();
    }

    /** Takes composites apart into steps that can be reordered, skipped and run one by one. */
    @Requirements({"atunko:CORE_0031"})
    public List<RecipeStep> flatten(List<RecipeEntry> recipes) {
        return activator.flatten(recipes);
    }

    /**
     * Runs a single recipe without options.
     *
     * @throws RecipeExecutionException when the recipe could not be run
     */
    @Requirements({"atunko:CORE_0003"})
    public ExecutionResult execute(String recipeName, List<SourceFile> sources) {
        return execute(List.of(new RecipeEntry(recipeName)), sources).orThrow();
    }

    /**
     * Runs the recipes in order, each on the output of the one before it, and returns one net change per file. A
     * recipe that cannot be run, or that fails on any file, is reported in {@link ExecutionResult#failures()} and
     * skipped.
     *
     * @param sources the parsed project; shared with other runs and never modified
     */
    @Requirements({
        "atunko:CORE_0024",
        "atunko:CORE_0024.2",
        "atunko:CORE_0024.6",
        "atunko:CORE_0024.8",
        "atunko:CORE_0024.9"
    })
    public ExecutionResult execute(List<RecipeEntry> recipes, List<SourceFile> sources) {
        SourceState state = new SourceState(sources);
        List<RecipeFailure> failures = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (RecipeEntry entry : recipes) {
            String name = entry.name();
            try {
                Recipe recipe = activator.activate(entry);
                if (entry.step() != null) {
                    name = name + " > " + stepName(recipe, entry.step().size());
                }
                RecipeRun run = recipe.run(new InMemoryLargeSourceSet(state.sources()), new InMemoryExecutionContext());
                List<Result> results = run.getChangeset().getAllResults();
                // Also of a recipe that failed: what it warned about may be why.
                warnings.addAll(RecipeProblems.describeWarnings(name, results));
                Optional<String> error = RecipeProblems.describeErrors(run);
                if (error.isPresent()) {
                    failures.add(new RecipeFailure(name, error.get()));
                } else {
                    state.accept(name, results);
                }
            } catch (RuntimeException e) {
                failures.add(new RecipeFailure(name, describe(e)));
            }
        }
        return new ExecutionResult(state.netChanges(), failures, warnings);
    }

    /** The recipe that a step actually runs, below the composites that were kept around it. */
    private static String stepName(Recipe recipe, int depth) {
        Recipe current = recipe;
        for (int i = 0; i < depth; i++) {
            List<Recipe> list = current.getRecipeList();
            // With preconditions, the first entry evaluates them and the part itself is wrapped to obey.
            Recipe last = list.get(list.size() - 1);
            current = last instanceof Recipe.DelegatingRecipe wrapper ? wrapper.getDelegate() : last;
        }
        return current.getName();
    }

    private static String describe(Throwable e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    /** The project as it stands between two recipes, and what each file looked like before the run. */
    private static final class SourceState {

        /** A file that was changed; {@code original} is {@code null} when the run created it. */
        private record Touched(@Nullable SourceFile original, Set<String> recipeNames) {}

        private final Map<UUID, SourceFile> current = new LinkedHashMap<>();
        private final Map<UUID, Touched> touched = new LinkedHashMap<>();
        private final List<Touched> deleted = new ArrayList<>();

        SourceState(List<SourceFile> sources) {
            sources.forEach(s -> current.put(s.getId(), s));
        }

        List<SourceFile> sources() {
            return List.copyOf(current.values());
        }

        void accept(String recipeName, List<Result> results) {
            for (Result result : results) {
                SourceFile before = result.getBefore();
                SourceFile after = result.getAfter();
                Touched file = before == null ? null : touched.remove(before.getId());
                if (file == null) {
                    file = new Touched(before, new LinkedHashSet<>());
                }
                file.recipeNames().add(recipeName);

                if (before != null && (after == null || !after.getId().equals(before.getId()))) {
                    current.remove(before.getId());
                }
                if (after != null) {
                    current.put(after.getId(), after);
                    touched.put(after.getId(), file);
                } else if (file.original() != null) {
                    deleted.add(file);
                }
            }
        }

        List<FileChange> netChanges() {
            List<FileChange> changes = new ArrayList<>();
            touched.forEach((id, file) -> {
                SourceFile after = current.get(id);
                if (after instanceof Quark) {
                    // A file that was seen but not read; there is no content to write.
                    return;
                }
                FileChange change = toFileChange(file, after);
                if (change.previousPath() != null || !change.after().equals(change.before())) {
                    changes.add(change);
                }
            });
            for (Touched file : deleted) {
                changes.add(new FileChange(
                        file.original().getSourcePath(),
                        FileContent.describe(file.original()),
                        null,
                        null,
                        List.copyOf(file.recipeNames()),
                        null));
            }
            return changes;
        }

        @Requirements({"atunko:CORE_0024.3"})
        private static FileChange toFileChange(Touched file, SourceFile after) {
            SourceFile original = file.original();
            Path path = after.getSourcePath();
            boolean moved = original != null && !original.getSourcePath().equals(path);
            FileContent content = FileContent.of(after);
            return new FileChange(
                    path,
                    original != null ? FileContent.describe(original) : null,
                    content.text(),
                    moved ? original.getSourcePath() : null,
                    List.copyOf(file.recipeNames()),
                    content.raw());
        }
    }
}
