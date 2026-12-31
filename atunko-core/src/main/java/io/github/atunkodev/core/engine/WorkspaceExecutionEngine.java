package io.github.atunkodev.core.engine;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.project.ParsedSourcesCache;
import io.github.atunkodev.core.project.ProjectEntry;
import io.github.atunkodev.core.project.Workspace;
import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.List;
import org.openrewrite.SourceFile;

/** Executes a recipe sequentially across all projects in a {@link Workspace}. */
public class WorkspaceExecutionEngine {

    private final RecipeExecutionEngine engine;
    private final ParsedSourcesCache sourceCache;

    public WorkspaceExecutionEngine(RecipeExecutionEngine engine, ParsedSourcesCache sourceCache) {
        this.engine = engine;
        this.sourceCache = sourceCache;
    }

    @Requirements({"atunko:CORE_0011", "atunko:CORE_0011.1"})
    public WorkspaceExecutionResult execute(String recipeName, Workspace workspace) {
        return execute(List.of(new RecipeEntry(recipeName)), workspace);
    }

    @Requirements({"atunko:CORE_0011", "atunko:CORE_0011.1", "atunko:WEB_0002.1"})
    public WorkspaceExecutionResult execute(List<RecipeEntry> recipes, Workspace workspace) {
        List<ProjectExecutionResult> results = new ArrayList<>();
        for (ProjectEntry entry : workspace.projects()) {
            results.add(executeProject(recipes, entry));
        }
        return new WorkspaceExecutionResult(results);
    }

    /** Runs the recipes on one project. Any failure, a failed recipe included, is captured as the project's failure. */
    @Requirements({"atunko:CORE_0011.1", "atunko:CORE_0024", "atunko:CORE_0030"})
    public ProjectExecutionResult executeProject(List<RecipeEntry> recipes, ProjectEntry entry) {
        try {
            List<SourceFile> sources = sourceCache.get(entry).sources();
            ExecutionResult result = engine.execute(recipes, sources)
                    .orThrow()
                    .withWarnings(entry.info().sourceWarnings(entry.projectDir()));
            return new ProjectExecutionResult(entry, result, null);
        } catch (Exception e) {
            return new ProjectExecutionResult(entry, null, e);
        }
    }
}
