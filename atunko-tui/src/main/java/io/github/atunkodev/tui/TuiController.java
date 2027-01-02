package io.github.atunkodev.tui;

import dev.tamboui.widgets.input.TextInputState;
import io.github.atunkodev.core.config.ConfigExportService;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.config.RunConfig;
import io.github.atunkodev.core.config.RunConfigService;
import io.github.atunkodev.core.engine.ChangeApplier;
import io.github.atunkodev.core.engine.ExecutionResult;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.atunkodev.core.engine.RecipeExecutionException;
import io.github.atunkodev.core.engine.WorkspaceExecutionEngine;
import io.github.atunkodev.core.engine.WorkspaceExecutionResult;
import io.github.atunkodev.core.project.ParsedSources;
import io.github.atunkodev.core.project.ParsedSourcesCache;
import io.github.atunkodev.core.project.ProjectEntry;
import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.SessionHolder;
import io.github.atunkodev.core.project.SourceCapability;
import io.github.atunkodev.core.project.SourceCapabilityHints;
import io.github.atunkodev.core.project.Workspace;
import io.github.atunkodev.core.recipe.FavoritesFilter;
import io.github.atunkodev.core.recipe.FavoritesService;
import io.github.atunkodev.core.recipe.RecentRecipesService;
import io.github.atunkodev.core.recipe.RecipeApplicability;
import io.github.atunkodev.core.recipe.RecipeApplicabilityService;
import io.github.atunkodev.core.recipe.RecipeCoverageUtils;
import io.github.atunkodev.core.recipe.RecipeInfo;
import io.github.atunkodev.core.recipe.RecipeSourceFilter;
import io.github.atunkodev.core.recipe.RecipeStep;
import io.github.atunkodev.core.recipe.SortOrder;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.openrewrite.SourceFile;

@Requirements({"atunko:TUI_0001"})
public class TuiController {

    public record DisplayRow(RecipeInfo recipe, boolean isSubRecipe, String parentName, int depth, String path) {}

    public static final class RecipeListState {

        @FunctionalInterface
        public interface RecipeSource {
            List<RecipeInfo> topLevelRecipes();
        }

        private final RecipeSource source;
        private final Set<String> selectedRecipes;
        private final Set<String> expandedRecipes = new LinkedHashSet<>();
        private final Set<String> partialRecipes = new LinkedHashSet<>();
        private final boolean cascade;
        private int highlightedIndex;

        public RecipeListState(RecipeSource source, Set<String> selectedRecipes) {
            this(source, selectedRecipes, true);
        }

        public RecipeListState(RecipeSource source, Set<String> selectedRecipes, boolean cascade) {
            this.source = source;
            this.selectedRecipes = selectedRecipes;
            this.cascade = cascade;
        }

        public List<DisplayRow> displayRows() {
            List<DisplayRow> rows = new ArrayList<>();
            for (RecipeInfo r : source.topLevelRecipes()) {
                String path = r.name();
                rows.add(new DisplayRow(r, false, null, 0, path));
                if (expandedRecipes.contains(r.name()) && r.isComposite()) {
                    addSubRows(rows, r, 1, path);
                }
            }
            return List.copyOf(rows);
        }

        private void addSubRows(List<DisplayRow> rows, RecipeInfo parent, int depth, String parentPath) {
            for (RecipeInfo sub : parent.recipeList()) {
                String path = parentPath + "/" + sub.name();
                rows.add(new DisplayRow(sub, true, parent.name(), depth, path));
                if (expandedRecipes.contains(sub.name()) && sub.isComposite()) {
                    addSubRows(rows, sub, depth + 1, path);
                }
            }
        }

        public void moveDown() {
            List<DisplayRow> rows = displayRows();
            if (!rows.isEmpty()) {
                highlightedIndex = (highlightedIndex + 1) % rows.size();
            }
        }

        public void moveUp() {
            List<DisplayRow> rows = displayRows();
            if (!rows.isEmpty()) {
                highlightedIndex = (highlightedIndex - 1 + rows.size()) % rows.size();
            }
        }

        public void toggleSelection() {
            highlightedRow().ifPresent(row -> {
                RecipeInfo recipe = row.recipe();
                String name = recipe.name();
                if (selectedRecipes.contains(name)) {
                    selectedRecipes.remove(name);
                    if (cascade && recipe.isComposite()) {
                        // Cascade-down deselect: also remove any sub-recipes that were
                        // explicitly selected (handles cascade-up scenario where all subs
                        // were individually selected and then composite is deselected)
                        Set<String> subs = new LinkedHashSet<>();
                        collectAllSubRecipeNames(recipe, subs);
                        selectedRecipes.removeAll(subs);
                    }
                } else {
                    selectedRecipes.add(name);
                    if (cascade && recipe.isComposite()) {
                        // Cascade-down select: add all transitive sub-recipes so that
                        // recomputePartialState can correctly compute composite state
                        Set<String> subs = new LinkedHashSet<>();
                        collectAllSubRecipeNames(recipe, subs);
                        selectedRecipes.addAll(subs);
                    }
                }
                if (cascade) {
                    // The composites the toggled row is listed under; its path is composite/.../recipe.
                    List<String> path = List.of(row.path().split("/"));
                    recomputePartialState(Set.copyOf(path.subList(0, path.size() - 1)));
                }
            });
        }

        public void selectAll() {
            Set<String> visibleNames =
                    displayRows().stream().map(r -> r.recipe().name()).collect(Collectors.toSet());
            selectedRecipes.addAll(visibleNames);
            if (cascade) {
                recomputePartialState(Set.of());
            }
        }

        public void deselectAll() {
            selectedRecipes.clear();
            if (cascade) {
                recomputePartialState(Set.of());
            }
        }

        public void expandAll(List<RecipeInfo> recipes) {
            for (RecipeInfo r : recipes) {
                if (r.isComposite()) {
                    expandedRecipes.add(r.name());
                    expandAll(r.recipeList());
                }
            }
        }

        public void cycleSelection(boolean clearAllOnDeselect) {
            Set<String> visibleNames =
                    displayRows().stream().map(r -> r.recipe().name()).collect(Collectors.toSet());
            boolean allSelected = visibleNames.stream().allMatch(selectedRecipes::contains);
            if (allSelected) {
                if (clearAllOnDeselect) {
                    selectedRecipes.clear();
                } else {
                    visibleNames.forEach(selectedRecipes::remove);
                }
            } else {
                selectedRecipes.addAll(visibleNames);
            }
            if (cascade) {
                recomputePartialState(Set.of());
            }
        }

        private static void collectAllSubRecipeNames(RecipeInfo composite, Set<String> result) {
            for (RecipeInfo sub : composite.recipeList()) {
                result.add(sub.name());
                if (sub.isComposite()) {
                    collectAllSubRecipeNames(sub, result);
                }
            }
        }

        /** @param toggledUnder composites that may become selected because all of their sub-recipes now are */
        private void recomputePartialState(Set<String> toggledUnder) {
            partialRecipes.clear();
            for (RecipeInfo r : source.topLevelRecipes()) {
                if (r.isComposite()) {
                    recomputeForComposite(r, toggledUnder);
                }
            }
        }

        private void recomputeForComposite(RecipeInfo composite, Set<String> toggledUnder) {
            for (RecipeInfo sub : composite.recipeList()) {
                if (sub.isComposite()) {
                    recomputeForComposite(sub, toggledUnder);
                }
            }
            Set<String> allSubs = new LinkedHashSet<>();
            collectAllSubRecipeNames(composite, allSubs);
            if (allSubs.isEmpty()) {
                return;
            }
            long selectedCount =
                    allSubs.stream().filter(selectedRecipes::contains).count();
            if (selectedCount == allSubs.size()) {
                // Cascade-up only for the composites the user is working in. Another composite can consist of the
                // same recipes, configured differently; selecting it would run it instead of what was picked.
                if (toggledUnder.contains(composite.name())) {
                    selectedRecipes.add(composite.name());
                }
                partialRecipes.remove(composite.name());
            } else if (selectedCount > 0) {
                // Some but not all sub-recipes selected → partial/indeterminate
                selectedRecipes.remove(composite.name());
                partialRecipes.add(composite.name());
            } else {
                // No sub-recipes selected
                selectedRecipes.remove(composite.name());
                partialRecipes.remove(composite.name());
            }
        }

        public Set<String> partialRecipes() {
            return Set.copyOf(partialRecipes);
        }

        public void expand(String recipeName) {
            expandedRecipes.add(recipeName);
        }

        public void collapse(String recipeName) {
            expandedRecipes.remove(recipeName);
            clampHighlightIndex();
        }

        public boolean isExpanded(String recipeName) {
            return expandedRecipes.contains(recipeName);
        }

        public Set<String> expandedRecipes() {
            return Set.copyOf(expandedRecipes);
        }

        public void expandHighlighted() {
            highlightedRow().ifPresent(row -> {
                if (row.recipe().isComposite()) {
                    expandedRecipes.add(row.recipe().name());
                }
            });
        }

        public void collapseHighlighted() {
            highlightedRow().ifPresent(row -> {
                if (expandedRecipes.contains(row.recipe().name())) {
                    expandedRecipes.remove(row.recipe().name());
                } else if (row.isSubRecipe() && row.parentName() != null) {
                    expandedRecipes.remove(row.parentName());
                }
                clampHighlightIndex();
            });
        }

        public int highlightedIndex() {
            return highlightedIndex;
        }

        public Optional<DisplayRow> highlightedRow() {
            List<DisplayRow> rows = displayRows();
            if (rows.isEmpty() || highlightedIndex >= rows.size()) {
                return Optional.empty();
            }
            return Optional.of(rows.get(highlightedIndex));
        }

        public Optional<RecipeInfo> highlightedRecipe() {
            return highlightedRow().map(DisplayRow::recipe);
        }

        public void resetHighlight() {
            highlightedIndex = 0;
        }

        public void setHighlightedIndex(int index) {
            highlightedIndex = index;
        }

        public void clearExpanded() {
            expandedRecipes.clear();
        }

        private void clampHighlightIndex() {
            List<DisplayRow> rows = displayRows();
            if (!rows.isEmpty() && highlightedIndex >= rows.size()) {
                highlightedIndex = rows.size() - 1;
            }
        }
    }

    private static final Logger LOG = Logger.getLogger(TuiController.class.getName());

    private final List<RecipeInfo> allRecipes;
    private final RunConfigService runConfigService;
    private final RecipeExecutionEngine engine;
    private final ParsedSourcesCache sourceCache;
    private final ChangeApplier changeApplier;
    private final WorkspaceExecutionEngine workspaceEngine;
    private final Path projectDir;
    private final List<ProjectEntry> workspaceProjects;
    private Screen currentScreen = Screen.BROWSER;
    private String searchQuery = "";
    private SortOrder sortOrder = SortOrder.NAME;
    private RecipeSourceFilter sourceFilter = RecipeSourceFilter.ALL;
    private FavoritesFilter favoritesFilter = FavoritesFilter.ALL;
    private final FavoritesService favoritesService;
    private final RecentRecipesService recentRecipesService;
    private final Set<String> selectedRecipes = new LinkedHashSet<>();
    private final Set<String> selectedTags = new LinkedHashSet<>();
    private boolean searchMode;
    private boolean showHelp;
    private ExecutionResult executionResult;
    private WorkspaceExecutionResult workspaceResult;
    private String executionError;
    private List<String> errorWarnings = List.of();
    private int warningScroll;
    // Until the panel has been drawn: what fits an 80 column terminal.
    private int warningWidth = 78;
    private boolean lastRunWasDryRun;
    private int selectedFileIndex = 0;
    private final RecipeApplicabilityService applicabilityService = new RecipeApplicabilityService();
    private Set<SourceCapability> sourceCapabilities = Set.of();

    private final RecipeListState browserState;

    // Run dialog state
    private List<String> runOrder = new ArrayList<>();
    private RecipeListState runState;
    private Function<List<RecipeEntry>, List<RecipeStep>> flattener;
    // The rows of a flattened run dialog that are parts of composites, by their key in runOrder.
    private final Map<String, RecipeStep> runSteps = new LinkedHashMap<>();
    // The browser's selection while the run dialog is flattened, otherwise null.
    private Set<String> selectionBeforeFlatten;
    private String flattenError;

    public TuiController(List<RecipeInfo> allRecipes) {
        this(allRecipes, new RunConfigService());
    }

    /** Convenience constructor for tests that point favorites and recent tracking at temporary files. */
    public TuiController(
            List<RecipeInfo> allRecipes, FavoritesService favoritesService, RecentRecipesService recentRecipesService) {
        this(
                allRecipes,
                new RunConfigService(),
                null,
                null,
                null,
                null,
                null,
                Path.of("."),
                favoritesService,
                recentRecipesService);
    }

    public TuiController(List<RecipeInfo> allRecipes, RunConfigService runConfigService) {
        this(allRecipes, runConfigService, null, null, null, Path.of("."));
    }

    public TuiController(
            List<RecipeInfo> allRecipes,
            RunConfigService runConfigService,
            RecipeExecutionEngine engine,
            ParsedSourcesCache sourceCache,
            ChangeApplier changeApplier,
            Path projectDir) {
        this(allRecipes, runConfigService, engine, sourceCache, changeApplier, null, null, projectDir);
    }

    public TuiController(
            List<RecipeInfo> allRecipes,
            RunConfigService runConfigService,
            RecipeExecutionEngine engine,
            ParsedSourcesCache sourceCache,
            ChangeApplier changeApplier,
            WorkspaceExecutionEngine workspaceEngine,
            Path projectDir) {
        this(
                allRecipes,
                runConfigService,
                engine,
                sourceCache,
                changeApplier,
                workspaceEngine,
                workspaceEngine != null ? SessionHolder.getProjectEntries() : null,
                projectDir);
    }

    public TuiController(
            List<RecipeInfo> allRecipes,
            RunConfigService runConfigService,
            RecipeExecutionEngine engine,
            ParsedSourcesCache sourceCache,
            ChangeApplier changeApplier,
            WorkspaceExecutionEngine workspaceEngine,
            List<ProjectEntry> workspaceProjects,
            Path projectDir) {
        this(
                allRecipes,
                runConfigService,
                engine,
                sourceCache,
                changeApplier,
                workspaceEngine,
                workspaceProjects,
                projectDir,
                new FavoritesService(),
                new RecentRecipesService());
    }

    public TuiController(
            List<RecipeInfo> allRecipes,
            RunConfigService runConfigService,
            RecipeExecutionEngine engine,
            ParsedSourcesCache sourceCache,
            ChangeApplier changeApplier,
            WorkspaceExecutionEngine workspaceEngine,
            List<ProjectEntry> workspaceProjects,
            Path projectDir,
            FavoritesService favoritesService,
            RecentRecipesService recentRecipesService) {
        this.allRecipes = List.copyOf(allRecipes);
        this.favoritesService = favoritesService;
        this.recentRecipesService = recentRecipesService;
        this.runConfigService = runConfigService;
        this.engine = engine;
        this.flattener = engine != null ? engine::flatten : entries -> List.of();
        this.sourceCache = sourceCache;
        this.changeApplier = changeApplier;
        this.workspaceEngine = workspaceEngine;
        this.workspaceProjects = workspaceProjects != null ? List.copyOf(workspaceProjects) : null;
        this.projectDir = projectDir;
        // Badges are shown before anything is parsed, so start from the project-type hint; the first run replaces
        // this with the capabilities the parse actually produced.
        this.sourceCapabilities = SourceCapabilityHints.forProjectDir(projectDir);
        this.browserState = new RecipeListState(this::recipes, selectedRecipes);
    }

    public Screen currentScreen() {
        return currentScreen;
    }

    public String searchQuery() {
        return searchQuery;
    }

    public SortOrder sortOrder() {
        return sortOrder;
    }

    public int highlightedIndex() {
        return browserState.highlightedIndex();
    }

    public Set<String> selectedRecipes() {
        return Set.copyOf(selectedRecipes);
    }

    @Requirements({"atunko:TUI_0008"})
    public List<RecipeInfo> recipes() {
        List<RecipeInfo> filtered = filterRecipes();
        List<RecipeInfo> sorted = new ArrayList<>(filtered);
        sorted.sort(sortOrder.comparator(recentRecipesService.recentNames()));
        return List.copyOf(sorted);
    }

    public Set<String> selectedTags() {
        return Set.copyOf(selectedTags);
    }

    public boolean isSearchMode() {
        return searchMode;
    }

    public boolean isShowHelp() {
        return showHelp;
    }

    public void toggleHelp() {
        this.showHelp = !this.showHelp;
    }

    // --- Browser list state (delegated to browserState) ---

    public Set<String> expandedRecipes() {
        return browserState.expandedRecipes();
    }

    @Requirements({"atunko:TUI_0001.13"})
    public void expandRecipe(String recipeName) {
        browserState.expand(recipeName);
    }

    @Requirements({"atunko:TUI_0001.13"})
    public void collapseRecipe(String recipeName) {
        browserState.collapse(recipeName);
    }

    public boolean isExpanded(String recipeName) {
        return browserState.isExpanded(recipeName);
    }

    public Optional<RecipeInfo> findRecipe(String name) {
        return allRecipes.stream().filter(r -> r.name().equals(name)).findFirst();
    }

    private Optional<RecipeInfo> findRecipeDeep(String name) {
        return findRecipeInSubtree(name, allRecipes);
    }

    private static Optional<RecipeInfo> findRecipeInSubtree(String name, List<RecipeInfo> recipes) {
        for (RecipeInfo r : recipes) {
            if (r.name().equals(name)) {
                return Optional.of(r);
            }
            if (r.isComposite()) {
                Optional<RecipeInfo> found = findRecipeInSubtree(name, r.recipeList());
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    @Requirements({"atunko:TUI_0001.16"})
    public Set<String> coveredRecipes() {
        Set<RecipeInfo> selectedInfos = selectedRecipes.stream()
                .flatMap(name -> findRecipe(name).stream())
                .collect(Collectors.toSet());
        return RecipeCoverageUtils.computeCovered(selectedInfos).stream()
                .map(RecipeInfo::name)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Capabilities of the source set this session operates on. Empty until a parse has reported them, which is the
     * honest answer: nothing has been parsed, so no build model exists.
     */
    public Set<SourceCapability> sourceCapabilities() {
        return sourceCapabilities;
    }

    public void setSourceCapabilities(Set<SourceCapability> capabilities) {
        this.sourceCapabilities = capabilities == null ? Set.of() : Set.copyOf(capabilities);
    }

    /** Whether {@code recipe} can act on the parsed source set, with a reason when it cannot. */
    @Requirements({"atunko:TUI_0004"})
    public RecipeApplicability applicability(RecipeInfo recipe) {
        return applicabilityService.applicability(recipe, sourceCapabilities);
    }

    @Requirements({"atunko:TUI_0001.16"})
    public List<String> includedIn(String recipeName) {
        Map<RecipeInfo, List<RecipeInfo>> index = RecipeCoverageUtils.buildReverseIndex(allRecipes);
        return findRecipeDeep(recipeName)
                .map(target -> index.getOrDefault(target, List.of()).stream()
                        .filter(p -> selectedRecipes.contains(p.name()))
                        .map(RecipeInfo::displayName)
                        .collect(Collectors.toUnmodifiableList()))
                .orElseGet(List::of);
    }

    @Requirements({"atunko:TUI_0001.12", "atunko:TUI_0001.13"})
    public List<DisplayRow> displayRows() {
        return browserState.displayRows();
    }

    public Optional<DisplayRow> highlightedDisplayRow() {
        return browserState.highlightedRow();
    }

    // --- Search ---

    @Requirements({"atunko:TUI_0001.3"})
    public void enterSearchMode() {
        this.searchMode = true;
    }

    public void exitSearchMode() {
        this.searchMode = false;
    }

    @Requirements({"atunko:TUI_0001.3"})
    public void setSearchQuery(String query) {
        this.searchQuery = query;
        browserState.resetHighlight();
    }

    @Requirements({"atunko:TUI_0001.6"})
    public void setSortOrder(SortOrder order) {
        this.sortOrder = order;
    }

    /** Cycles the sort order Name → Tags → Recent → Name. */
    @Requirements({"atunko:TUI_0008"})
    public void cycleSortOrder() {
        SortOrder[] orders = SortOrder.values();
        this.sortOrder = orders[(sortOrder.ordinal() + 1) % orders.length];
    }

    // --- Recipe source filter ---

    @Requirements({"atunko:TUI_0006"})
    public RecipeSourceFilter sourceFilter() {
        return sourceFilter;
    }

    /** Cycles the recipe source filter All → Bundled → User → All and resets the highlight. */
    @Requirements({"atunko:TUI_0006"})
    public void cycleSourceFilter() {
        this.sourceFilter = sourceFilter.next();
        browserState.resetHighlight();
    }

    // --- Favorites ---

    @Requirements({"atunko:TUI_0007"})
    public FavoritesFilter favoritesFilter() {
        return favoritesFilter;
    }

    /** Cycles the favorites filter All → Favorites → All and resets the highlight. */
    @Requirements({"atunko:TUI_0007"})
    public void cycleFavoritesFilter() {
        this.favoritesFilter = favoritesFilter.next();
        browserState.resetHighlight();
    }

    /** Toggles favorite on the highlighted recipe, persisted through the core favorites service. */
    @Requirements({"atunko:TUI_0007"})
    public void toggleFavorite() {
        browserState.highlightedRecipe().ifPresent(recipe -> {
            try {
                favoritesService.toggle(recipe.name());
            } catch (IOException e) {
                LOG.warning(() -> "Could not persist favorite for " + recipe.name() + ": " + e);
            }
            // Unfavoriting under an active favorites filter shrinks the list — keep the highlight in range.
            browserState.clampHighlightIndex();
        });
    }

    @Requirements({"atunko:TUI_0007.1"})
    public boolean isFavorite(String recipeName) {
        return favoritesService.isFavorite(recipeName);
    }

    /** The favorite recipe names, the shape the list renderer consumes for the star marker. */
    @Requirements({"atunko:TUI_0007.1"})
    public Set<String> favoriteRecipes() {
        return favoritesService.favorites();
    }

    public Optional<RecipeInfo> highlightedRecipe() {
        return browserState.highlightedRecipe();
    }

    // --- Navigation ---

    @Requirements({"atunko:TUI_0001.12"})
    public void moveDown() {
        browserState.moveDown();
    }

    @Requirements({"atunko:TUI_0001.12"})
    public void moveUp() {
        browserState.moveUp();
    }

    // --- Selection ---

    @Requirements({"atunko:TUI_0001.5", "atunko:TUI_0001.17"})
    public void toggleSelection() {
        browserState.toggleSelection();
        loadedRecipes.retainAll(selectedRecipes);
    }

    @Requirements({"atunko:TUI_0001.17"})
    public Set<String> partialRecipes() {
        return browserState.partialRecipes();
    }

    @Requirements({"atunko:TUI_0001.5"})
    public void cycleSelection() {
        browserState.cycleSelection(true);
        loadedRecipes.retainAll(selectedRecipes);
        LOG.fine(() -> "Cycle selection: " + selectedRecipes.size() + " selected");
    }

    @Requirements({"atunko:TUI_0001.5"})
    public void selectAll() {
        browserState.selectAll();
    }

    @Requirements({"atunko:TUI_0001.5"})
    public void deselectAll() {
        browserState.deselectAll();
        loadedRecipes.retainAll(selectedRecipes);
    }

    public void expandAll() {
        browserState.expandAll(recipes());
    }

    public void collapseAll() {
        browserState.clearExpanded();
    }

    public void nextSearchMatch() {
        int size = displayRows().size();
        if (size == 0) {
            return;
        }
        browserState.setHighlightedIndex((browserState.highlightedIndex() + 1) % size);
    }

    public void prevSearchMatch() {
        int size = displayRows().size();
        if (size == 0) {
            return;
        }
        browserState.setHighlightedIndex((browserState.highlightedIndex() - 1 + size) % size);
    }

    @Requirements({"atunko:TUI_0001.13"})
    public void collapseHighlighted() {
        browserState.collapseHighlighted();
    }

    // --- Screen navigation ---

    @Requirements({"atunko:TUI_0001.4"})
    public void openDetail() {
        currentScreen = Screen.DETAIL;
    }

    public void goBack() {
        endFlattening();
        currentScreen = Screen.BROWSER;
    }

    @Requirements({"atunko:TUI_0001.11"})
    public void openTagBrowser() {
        currentScreen = Screen.TAG_BROWSER;
    }

    @Requirements({"atunko:TUI_0001.11"})
    public List<String> allTags() {
        Set<String> tags = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        allRecipes.forEach(r -> tags.addAll(r.tags()));
        return List.copyOf(tags);
    }

    @Requirements({"atunko:TUI_0001.11"})
    public void toggleTag(String tag) {
        if (!selectedTags.remove(tag)) {
            selectedTags.add(tag);
        }
    }

    @Requirements({"atunko:TUI_0001.11"})
    public void applyTagFilter() {
        browserState.resetHighlight();
        this.currentScreen = Screen.BROWSER;
    }

    @Requirements({"atunko:TUI_0001.11"})
    public void clearTagFilter() {
        this.selectedTags.clear();
        browserState.resetHighlight();
    }

    public void clearAll() {
        this.searchQuery = "";
        this.selectedTags.clear();
        this.selectedRecipes.clear();
        this.recipeOptions.clear();
        this.recipeExcludes.clear();
        this.loadedRecipes.clear();
        this.sourceFilter = RecipeSourceFilter.ALL;
        this.favoritesFilter = FavoritesFilter.ALL;
        browserState.resetHighlight();
    }

    // --- Run dialog ---

    public List<String> runOrder() {
        return List.copyOf(runOrder);
    }

    public int runHighlightIndex() {
        return runState != null ? runState.highlightedIndex() : 0;
    }

    public Set<String> runExpandedRecipes() {
        return runState != null ? runState.expandedRecipes() : Set.of();
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void openConfirmRun() {
        endFlattening();
        runOrder = selectedWithoutParts();
        runState = new RecipeListState(this::resolveRunRecipes, selectedRecipes, false);
        currentScreen = Screen.CONFIRM_RUN;
        LOG.fine(() -> "Opened run dialog with " + runOrder.size() + " recipes");
    }

    /**
     * The selected recipes, without those that a selected composite already runs. Selecting a composite also selects
     * its sub-recipes, and running them on their own would run them without the options the composite gives them.
     */
    @Requirements({"atunko:TUI_0001.32"})
    private List<String> selectedWithoutParts() {
        Set<String> coveredBySelectedComposites = coveredRecipes();
        // A recipe with options of its own is not the same run as the one inside a composite.
        return selectedRecipes.stream()
                .filter(name -> !coveredBySelectedComposites.contains(name)
                        || recipeOptions.containsKey(name)
                        // Dropping it would also drop its exclusions, which the engine has to check.
                        || recipeExcludes.containsKey(name)
                        || isListedBesideExclusion(name))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /** A recipe that a composite with exclusions contains and the loaded configuration also lists is meant to run. */
    private boolean isListedBesideExclusion(String name) {
        return loadedRecipes.contains(name)
                && recipeExcludes.keySet().stream()
                        .filter(selectedRecipes::contains)
                        .flatMap(composite -> findRecipeDeep(composite).stream())
                        .anyMatch(composite -> {
                            Set<String> inside = new HashSet<>();
                            RecipeListState.collectAllSubRecipeNames(composite, inside);
                            return inside.contains(name);
                        });
    }

    private List<RecipeInfo> resolveRunRecipes() {
        List<RecipeInfo> result = new ArrayList<>();
        for (String name : runOrder) {
            RecipeStep step = runSteps.get(name);
            result.add(
                    step != null
                            ? new RecipeInfo(name, step.displayName(), null, step.tags())
                            : findRecipe(name).orElse(new RecipeInfo(name, name, null, Set.of())));
        }
        return result;
    }

    @Requirements({"atunko:TUI_0001.14"})
    public List<DisplayRow> runDisplayRows() {
        return runState != null ? runState.displayRows() : List.of();
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void moveRunHighlightUp() {
        if (runState != null) {
            runState.moveUp();
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void moveRunHighlightDown() {
        if (runState != null) {
            runState.moveDown();
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void moveRunRecipeUp() {
        if (runState == null) {
            return;
        }
        List<DisplayRow> rows = runState.displayRows();
        int highlightIdx = runState.highlightedIndex();
        if (rows.isEmpty() || highlightIdx >= rows.size()) {
            return;
        }
        DisplayRow row = rows.get(highlightIdx);
        if (row.isSubRecipe()) {
            return;
        }
        int orderIndex = runOrder.indexOf(row.recipe().name());
        if (orderIndex > 0) {
            Collections.swap(runOrder, orderIndex, orderIndex - 1);
            List<DisplayRow> newRows = runState.displayRows();
            for (int i = 0; i < newRows.size(); i++) {
                if (newRows.get(i).recipe().name().equals(row.recipe().name())
                        && !newRows.get(i).isSubRecipe()) {
                    runState.setHighlightedIndex(i);
                    break;
                }
            }
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void moveRunRecipeDown() {
        if (runState == null) {
            return;
        }
        List<DisplayRow> rows = runState.displayRows();
        int highlightIdx = runState.highlightedIndex();
        if (rows.isEmpty() || highlightIdx >= rows.size()) {
            return;
        }
        DisplayRow row = rows.get(highlightIdx);
        if (row.isSubRecipe()) {
            return;
        }
        int orderIndex = runOrder.indexOf(row.recipe().name());
        if (orderIndex >= 0 && orderIndex < runOrder.size() - 1) {
            Collections.swap(runOrder, orderIndex, orderIndex + 1);
            List<DisplayRow> newRows = runState.displayRows();
            for (int i = 0; i < newRows.size(); i++) {
                if (newRows.get(i).recipe().name().equals(row.recipe().name())
                        && !newRows.get(i).isSubRecipe()) {
                    runState.setHighlightedIndex(i);
                    break;
                }
            }
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void toggleRunRecipe() {
        if (runState != null) {
            runState.toggleSelection();
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void cycleRunSelection() {
        if (runState != null) {
            runState.cycleSelection(false);
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void selectAllRun() {
        if (runState != null) {
            runState.selectAll();
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void deselectAllRun() {
        if (runState != null) {
            runState.deselectAll();
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void expandRunRecipe() {
        if (runState != null) {
            runState.expandHighlighted();
        }
    }

    @Requirements({"atunko:TUI_0001.14"})
    public void collapseRunRecipe() {
        if (runState != null) {
            runState.collapseHighlighted();
        }
    }

    @Requirements({"atunko:TUI_0001.14.1", "atunko:CORE_0032"})
    public void flattenAllRunRecipes() {
        if (runState == null) {
            return;
        }
        flattenError = null;
        List.copyOf(runOrder).forEach(this::flattenComposite);
    }

    @Requirements({"atunko:TUI_0001.14", "atunko:CORE_0032"})
    public void flattenRunRecipe() {
        if (runState == null) {
            return;
        }
        flattenError = null;
        List<DisplayRow> rows = runState.displayRows();
        int highlightIdx = runState.highlightedIndex();
        if (rows.isEmpty()
                || highlightIdx >= rows.size()
                || rows.get(highlightIdx).isSubRecipe()) {
            return;
        }
        flattenComposite(rows.get(highlightIdx).recipe().name());
    }

    /** Replaces the row of a composite by the rows of its steps. */
    private void flattenComposite(String key) {
        if (findRecipe(key).filter(RecipeInfo::isComposite).isEmpty()) {
            return;
        }
        Map<String, RecipeStep> flat = new LinkedHashMap<>();
        try {
            for (RecipeStep step : flattener.apply(List.of(toEntry(key)))) {
                // A recipe that stays whole keeps its name, so that its options can still be edited.
                flat.put(rowKey(step), step);
            }
        } catch (RuntimeException e) {
            LOG.warning(() -> "Could not flatten: " + e);
            flattenError = describe(e);
            return;
        }
        if (flat.isEmpty() || flat.keySet().equals(Set.of(key))) {
            return;
        }
        if (selectionBeforeFlatten == null) {
            selectionBeforeFlatten = new LinkedHashSet<>(selectedRecipes);
        }
        int at = runOrder.indexOf(key);
        runOrder.remove(at);
        // A step that already has a row stays where it is, as the user may have put it there. The composite's other
        // steps go around it in the composite's order.
        int next = at;
        for (Map.Entry<String, RecipeStep> entry : flat.entrySet()) {
            String step = entry.getKey();
            int listed = runOrder.indexOf(step);
            if (listed >= 0) {
                // A row that now also stands for the composite's part takes the composite's options, like any
                // other step. Editing them would silently change what the composite runs.
                if (entry.getValue().entry().step() != null) {
                    runSteps.putIfAbsent(step, entry.getValue());
                }
                next = Math.max(next, listed + 1);
                continue;
            }
            runOrder.add(next++, step);
            if (entry.getValue().entry().step() != null) {
                runSteps.put(step, entry.getValue());
            }
        }
        if (selectedRecipes.remove(key)) {
            // Selecting the composite selected the composites inside it too; only rows stay selected.
            Set<String> inside = new HashSet<>();
            findRecipe(key).ifPresent(composite -> RecipeListState.collectAllSubRecipeNames(composite, inside));
            inside.stream().filter(name -> !runOrder.contains(name)).forEach(selectedRecipes::remove);
            selectedRecipes.addAll(flat.keySet());
        }
        // Only now: this also keeps the highlight inside the list, which may have become shorter.
        runState.collapse(key);
    }

    private String rowKey(RecipeStep step) {
        if (step.entry().step() == null) {
            return step.entry().name();
        }
        String name = step.name();
        if (!runOrder.contains(name)) {
            return step.id();
        }
        RecipeStep listed = runSteps.get(name);
        if (listed != null) {
            return listed.id().equals(step.id()) ? name : step.id();
        }
        // The recipe also has a row of its own. The two are one run only when they are configured alike.
        if (isSameRun(name, step)) {
            return name;
        }
        // The id of an unconfigured part is the bare name, which that row has taken.
        return step.id().equals(name) ? name + " (in composite)" : step.id();
    }

    private boolean isSameRun(String row, RecipeStep step) {
        try {
            List<RecipeStep> own = flattener.apply(List.of(toEntry(row)));
            return own.size() == 1 && own.get(0).id().equals(step.id());
        } catch (RuntimeException e) {
            // A row that cannot be set up is not the same run; the composite's part has to stay.
            LOG.fine(() -> "Could not set up " + row + ": " + e);
            return false;
        }
    }

    /** Leaving the run dialog brings back the composites that were selected. */
    private void endFlattening() {
        flattenError = null;
        if (selectionBeforeFlatten == null) {
            return;
        }
        selectedRecipes.clear();
        selectedRecipes.addAll(selectionBeforeFlatten);
        selectionBeforeFlatten = null;
        runOrder = new ArrayList<>();
        runState = null;
        runSteps.clear();
    }

    public boolean isFlattened() {
        return selectionBeforeFlatten != null;
    }

    /** Why the last attempt to flatten did nothing. */
    public Optional<String> flattenError() {
        return Optional.ofNullable(flattenError);
    }

    /** Whether the row is a part of a composite, whose options the composite decides. */
    public boolean isRunStep(String key) {
        return runSteps.containsKey(key);
    }

    void setFlattener(Function<List<RecipeEntry>, List<RecipeStep>> flattener) {
        this.flattener = flattener;
    }

    // --- Execution ---

    public Optional<ExecutionResult> executionResult() {
        return Optional.ofNullable(executionResult);
    }

    /** The warnings of a failed run. */
    @Requirements({"atunko:CORE_0024.9"})
    public List<String> errorWarnings() {
        return errorWarnings;
    }

    /** The columns inside the warnings panel, as last drawn. */
    public int warningWidth() {
        return warningWidth;
    }

    public void warningWidth(int columns) {
        warningWidth = Math.max(1, columns);
    }

    /** The index of the first warning row shown. */
    public int warningScroll() {
        return warningScroll;
    }

    @Requirements({"atunko:CORE_0024.9"})
    public void scrollWarnings(int count, int last) {
        warningScroll = Math.max(0, Math.min(last, warningScroll + count));
    }

    /** The message of the last run that could not produce a result, e.g. a failed project scan. */
    @Requirements({"atunko:TUI_0005.1"})
    public Optional<String> executionError() {
        return Optional.ofNullable(executionError);
    }

    @Requirements({"atunko:TUI_0002.4"})
    public WorkspaceExecutionResult lastWorkspaceResult() {
        return workspaceResult;
    }

    public boolean lastRunWasDryRun() {
        return lastRunWasDryRun;
    }

    @Requirements({"atunko:TUI_0001.29", "atunko:TUI_0001.30"})
    public int selectedFileIndex() {
        return selectedFileIndex;
    }

    @Requirements({"atunko:TUI_0001.29"})
    public void moveFileDown() {
        int size = executionResult == null ? 0 : executionResult.changes().size();
        if (size > 0) {
            selectedFileIndex = Math.min(selectedFileIndex + 1, size - 1);
        }
    }

    @Requirements({"atunko:TUI_0001.29"})
    public void moveFileUp() {
        selectedFileIndex = Math.max(0, selectedFileIndex - 1);
    }

    @Requirements({"atunko:TUI_0001.30"})
    public void openFileDiff() {
        if (executionResult != null && !executionResult.changes().isEmpty()) {
            currentScreen = Screen.FILE_DIFF;
        }
    }

    @Requirements({"atunko:TUI_0001.30"})
    public void returnFromFileDiff() {
        currentScreen = Screen.EXECUTION_RESULTS;
    }

    @Requirements({"atunko:TUI_0002"})
    public boolean isWorkspaceMode() {
        return workspaceEngine != null;
    }

    @Requirements({"atunko:TUI_0002.2"})
    public List<ProjectEntry> workspaceProjects() {
        return workspaceProjects != null ? workspaceProjects : List.of();
    }

    @Requirements({"atunko:TUI_0002.5"})
    public Path runsDir() {
        return projectDir.resolve("atunko/runs");
    }

    /**
     * Shows a failed run — the session stays alive so the user can fix the cause and run again.
     */
    @Requirements({"atunko:TUI_0005.1"})
    public void showExecutionError(String message) {
        showExecutionError(message, List.of());
    }

    /** Shows a failed run together with what its recipes warned about. */
    @Requirements({"atunko:TUI_0005.1", "atunko:CORE_0024.9"})
    public void showExecutionError(String message, List<String> warnings) {
        this.errorWarnings = List.copyOf(warnings);
        this.warningScroll = 0;
        this.executionError = message;
        this.executionResult = null;
        this.workspaceResult = null;
        this.selectedFileIndex = 0;
        this.currentScreen = Screen.EXECUTION_RESULTS;
    }

    @Requirements({"atunko:TUI_0001.8"})
    public void showDryRunResult(ExecutionResult result) {
        this.warningScroll = 0;
        this.executionError = null;
        this.executionResult = result;
        this.lastRunWasDryRun = true;
        this.selectedFileIndex = 0;
        this.currentScreen = Screen.EXECUTION_RESULTS;
    }

    @Requirements({"atunko:TUI_0001.9"})
    public void showExecutionResult(ExecutionResult result) {
        this.warningScroll = 0;
        this.executionError = null;
        this.executionResult = result;
        this.lastRunWasDryRun = false;
        this.selectedFileIndex = 0;
        this.currentScreen = Screen.EXECUTION_RESULTS;
    }

    public Path projectDir() {
        return projectDir;
    }

    @Requirements({"atunko:TUI_0001.8", "atunko:TUI_0001.9", "atunko:TUI_0002.3", "atunko:TUI_0005"})
    public void runSelectedRecipes(boolean dryRun) {
        LOG.fine(() -> "Running " + (dryRun ? "dry-run" : "execution") + " for " + runOrder.size() + " recipes");

        this.executionError = null;
        List<String> recipesToRun =
                runOrder.stream().filter(selectedRecipes::contains).toList();

        if (isWorkspaceMode()) {
            Workspace workspace = new Workspace(projectDir, workspaceProjects);
            WorkspaceExecutionResult wsResult = workspaceEngine.execute(toEntries(recipesToRun), workspace);
            recordRecentRecipes(toEntries(recipesToRun).stream()
                    .map(RecipeEntry::name)
                    .distinct()
                    .toList());
            if (!dryRun && changeApplier != null) {
                wsResult.results().stream()
                        .filter(r -> r.succeeded() && r.result() != null)
                        .forEach(r -> changeApplier.apply(
                                r.entry().projectDir(), r.result().changes()));
            }
            this.workspaceResult = wsResult;
            this.warningScroll = 0;
            this.lastRunWasDryRun = dryRun;
            this.currentScreen = Screen.WORKSPACE_RESULTS;
            return;
        }

        if (engine == null || sourceCache == null) {
            return;
        }

        // The project scan is deferred to the first run, so it happens here rather than at startup.
        try {
            SessionHolder.ensureScanned();
        } catch (RuntimeException e) {
            LOG.warning(() -> "Project scan failed: " + e);
            showExecutionError("Project scan failed: " + describe(e));
            return;
        }

        ProjectInfo projectInfo = SessionHolder.getProjectInfo();
        ExecutionResult combined = null;
        // Parse (or fingerprint-check) and execute inside a guard: a file vanishing mid-walk or a parse
        // failure must land on the error screen like a scan failure does, not escape into the event loop.
        try {
            ParsedSources parsed = sourceCache.get(
                    projectDir, projectInfo != null ? projectInfo : ProjectInfo.ofDirectory(projectDir, null));
            setSourceCapabilities(parsed.capabilities());
            List<SourceFile> sources = parsed.sources();

            ProjectInfo parsedInfo = sourceCache.parsedWith(
                    projectDir, projectInfo != null ? projectInfo : ProjectInfo.ofDirectory(projectDir, null));
            combined = engine.execute(toEntries(recipesToRun), sources)
                    .withWarnings(parsedInfo.sourceWarnings(projectDir))
                    .orThrow();
            if (!dryRun && changeApplier != null) {
                changeApplier.apply(projectDir, combined.changes());
            }
        } catch (RuntimeException e) {
            LOG.warning(() -> "Recipe execution failed: " + e);
            // A result here means the recipes ran and writing their changes failed.
            List<String> warnings = combined != null ? combined.warnings() : List.of();
            if (e instanceof RecipeExecutionException failed) {
                warnings = failed.warnings();
            }
            showExecutionError("Execution failed: " + describe(e), warnings);
            return;
        }
        // Recorded only after the run actually executed — an aborted run must not surface under Sort:Recent.
        recordRecentRecipes(toEntries(recipesToRun).stream()
                .map(RecipeEntry::name)
                .distinct()
                .toList());
        if (dryRun) {
            showDryRunResult(combined);
        } else {
            showExecutionResult(combined);
        }
    }

    private static String describe(Throwable e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    /** Records executed recipes through the core recently-used service; a persistence failure never blocks the run. */
    @Requirements({"atunko:TUI_0008"})
    private void recordRecentRecipes(List<String> recipeNames) {
        try {
            recentRecipesService.record(recipeNames);
        } catch (IOException e) {
            LOG.warning(() -> "Could not record recently used recipes: " + e);
        }
    }

    @Requirements({"atunko:TUI_0001.10"})
    public void saveRunConfig(Path file) throws IOException {
        runConfigService.save(new RunConfig(toEntries(selectedWithoutParts())), file);
    }

    /** The recipes together with the options configured for them. */
    @Requirements({"atunko:TUI_0001.26", "atunko:CORE_0008.2"})
    private List<RecipeEntry> toEntries(Collection<String> recipeNames) {
        return recipeNames.stream().map(this::toEntry).toList();
    }

    private RecipeEntry toEntry(String key) {
        RecipeStep step = runSteps.get(key);
        if (step != null) {
            return step.entry();
        }
        Map<String, Object> opts = recipeOptions.get(key);
        return new RecipeEntry(key, (opts != null && !opts.isEmpty()) ? opts : null, recipeExcludes.get(key));
    }

    @Requirements({"atunko:TUI_0001.19", "atunko:TUI_0001.31"})
    public void loadRunConfig(RunConfig config) {
        endFlattening();
        selectedRecipes.clear();
        recipeOptions.clear();
        recipeExcludes.clear();
        loadedRecipes.clear();
        for (RecipeEntry entry : config.recipes()) {
            selectedRecipes.add(entry.name());
            loadedRecipes.add(entry.name());
            if (entry.exclude() != null && !entry.exclude().isEmpty()) {
                recipeExcludes.put(entry.name(), List.copyOf(entry.exclude()));
            }
            if (entry.options() != null && !entry.options().isEmpty()) {
                recipeOptions.put(entry.name(), new LinkedHashMap<>(entry.options()));
            }
        }
        browserState.resetHighlight();
    }

    @Requirements({"atunko:TUI_0001.19", "atunko:TUI_0002.5"})
    public List<Path> listRunConfigs() {
        try {
            return new RunConfigService().list(runsDir());
        } catch (IOException e) {
            return List.of();
        }
    }

    private int loadConfigHighlightIndex = 0;
    private List<Path> configFiles = List.of();

    public void openLoadConfig() {
        configFiles = listRunConfigs();
        loadConfigHighlightIndex = 0;
        currentScreen = Screen.LOAD_CONFIG;
    }

    public List<Path> configFiles() {
        return configFiles;
    }

    public int loadConfigHighlightIndex() {
        return loadConfigHighlightIndex;
    }

    @Requirements({"atunko:TUI_0001.27"})
    public void moveLoadConfigDown() {
        if (!configFiles.isEmpty()) {
            loadConfigHighlightIndex = Math.min(loadConfigHighlightIndex + 1, configFiles.size() - 1);
        }
    }

    @Requirements({"atunko:TUI_0001.27"})
    public void moveLoadConfigUp() {
        loadConfigHighlightIndex = Math.max(0, loadConfigHighlightIndex - 1);
    }

    @Requirements({"atunko:TUI_0001.27"})
    public void setLoadConfigHighlightIndex(int idx) {
        if (!configFiles.isEmpty()) {
            loadConfigHighlightIndex = Math.max(0, Math.min(idx, configFiles.size() - 1));
        }
    }

    public void confirmLoadConfig() throws IOException {
        if (configFiles.isEmpty()) {
            return;
        }
        RunConfig config = runConfigService.load(configFiles.get(loadConfigHighlightIndex));
        loadRunConfig(config);
        currentScreen = Screen.BROWSER;
    }

    // Export state
    public enum ExportFormat {
        GRADLE,
        MAVEN
    }

    private ExportFormat exportFormat = ExportFormat.GRADLE;
    private ConfigExportService.ExportMode exportMode = ConfigExportService.ExportMode.MINIMAL;
    private boolean showExport = false;

    @Requirements({"atunko:TUI_0001.21"})
    public boolean isShowExport() {
        return showExport;
    }

    @Requirements({"atunko:TUI_0001.21"})
    public void openExport() {
        // An export lists recipes by name, which cannot say which part of a composite is meant.
        if (isFlattened()) {
            return;
        }
        this.showExport = true;
    }

    @Requirements({"atunko:TUI_0001.21"})
    public void closeExport() {
        this.showExport = false;
    }

    @Requirements({"atunko:TUI_0001.22"})
    public ExportFormat exportFormat() {
        return exportFormat;
    }

    @Requirements({"atunko:TUI_0001.22"})
    public void setExportFormat(ExportFormat format) {
        this.exportFormat = format;
    }

    @Requirements({"atunko:TUI_0001.23"})
    public ConfigExportService.ExportMode exportMode() {
        return exportMode;
    }

    @Requirements({"atunko:TUI_0001.23"})
    public void toggleExportMode() {
        this.exportMode = exportMode == ConfigExportService.ExportMode.MINIMAL
                ? ConfigExportService.ExportMode.FULL
                : ConfigExportService.ExportMode.MINIMAL;
    }

    // Recipe options state
    private final Map<String, Map<String, Object>> recipeOptions = new HashMap<>();
    // Exclusions only come from a loaded run configuration, as do the recipes it lists in their own right.
    private final Map<String, List<String>> recipeExcludes = new HashMap<>();
    private final Set<String> loadedRecipes = new HashSet<>();
    private boolean showOptions = false;
    private boolean optionsEditing = false;
    private final TextInputState optionsEditState = new TextInputState();

    public TextInputState optionsEditState() {
        return optionsEditState;
    }

    private String focusedRecipeForOptions = null;
    private int focusedOptionIndex = 0;

    @Requirements({"atunko:TUI_0001.25"})
    public Map<String, Object> getRecipeOptions(String recipeName) {
        return recipeOptions.getOrDefault(recipeName, Map.of());
    }

    @Requirements({"atunko:TUI_0001.25"})
    public void setRecipeOption(String recipeName, String optionName, Object value) {
        recipeOptions.computeIfAbsent(recipeName, k -> new LinkedHashMap<>()).put(optionName, value);
    }

    @Requirements({"atunko:TUI_0001.25"})
    public void clearRecipeOption(String recipeName, String optionName) {
        Map<String, Object> opts = recipeOptions.get(recipeName);
        if (opts != null) {
            opts.remove(optionName);
            if (opts.isEmpty()) {
                recipeOptions.remove(recipeName);
            }
        }
    }

    @Requirements({"atunko:TUI_0001.24"})
    public boolean isShowOptions() {
        return showOptions;
    }

    @Requirements({"atunko:TUI_0001.24"})
    public void openOptions(String recipeName) {
        this.focusedRecipeForOptions = recipeName;
        this.focusedOptionIndex = 0;
        this.optionsEditing = false;
        this.optionsEditState.clear();
        this.showOptions = true;
    }

    @Requirements({"atunko:TUI_0001.24"})
    public void closeOptions() {
        this.showOptions = false;
        this.optionsEditing = false;
        this.optionsEditState.clear();
        this.focusedRecipeForOptions = null;
        this.focusedOptionIndex = 0;
    }

    @Requirements({"atunko:TUI_0001.24"})
    public boolean isOptionsEditing() {
        return optionsEditing;
    }

    @Requirements({"atunko:TUI_0001.24"})
    public void startOptionsEditing() {
        this.optionsEditing = true;
    }

    @Requirements({"atunko:TUI_0001.24"})
    public void stopOptionsEditing() {
        this.optionsEditing = false;
        this.optionsEditState.clear();
    }

    @Requirements({"atunko:TUI_0001.25"})
    public void cycleRecipeOptionBoolean(String recipeName, String optionName) {
        Object cur = getRecipeOptions(recipeName).get(optionName);
        if (cur == null) {
            setRecipeOption(recipeName, optionName, Boolean.TRUE);
        } else if (Boolean.TRUE.equals(cur)) {
            setRecipeOption(recipeName, optionName, Boolean.FALSE);
        } else {
            clearRecipeOption(recipeName, optionName);
        }
    }

    @Requirements({"atunko:TUI_0001.24"})
    public String focusedRecipeForOptions() {
        return focusedRecipeForOptions;
    }

    @Requirements({"atunko:TUI_0001.24"})
    public int focusedOptionIndex() {
        return focusedOptionIndex;
    }

    @Requirements({"atunko:TUI_0001.24"})
    public void moveOptionHighlightDown(int optionCount) {
        if (optionCount > 0) {
            focusedOptionIndex = (focusedOptionIndex + 1) % optionCount;
        }
    }

    @Requirements({"atunko:TUI_0001.24"})
    public void moveOptionHighlightUp(int optionCount) {
        if (optionCount > 0) {
            focusedOptionIndex = (focusedOptionIndex - 1 + optionCount) % optionCount;
        }
    }

    @Requirements({"atunko:TUI_0001.21", "atunko:TUI_0001.26"})
    public RunConfig buildRunConfig() {
        return new RunConfig(
                toEntries(runOrder.stream().filter(selectedRecipes::contains).toList()));
    }

    private boolean saveConfigMode = false;
    private String saveConfigName = "";

    public boolean isSaveConfigMode() {
        return saveConfigMode;
    }

    public String saveConfigName() {
        return saveConfigName;
    }

    public void enterSaveConfigMode() {
        saveConfigMode = true;
        saveConfigName = "";
    }

    public void exitSaveConfigMode() {
        saveConfigMode = false;
        saveConfigName = "";
    }

    public void setSaveConfigName(String name) {
        saveConfigName = name;
    }

    public void confirmSaveConfig() throws IOException {
        if (saveConfigName.isBlank()) {
            exitSaveConfigMode();
            return;
        }
        if (!RunConfigService.isValidName(saveConfigName)) {
            // Stay in save mode, where the header says what is wrong with the name
            return;
        }
        Path dir = runsDir();
        Files.createDirectories(dir);
        saveRunConfig(dir.resolve(saveConfigName + ".yml"));
        exitSaveConfigMode();
    }

    @Requirements({"atunko:TUI_0001.27"})
    public int mouseRowToIndex(int mouseY, int headerRows, int rowCount) {
        int idx = mouseY - headerRows;
        if (idx < 0 || idx >= rowCount) {
            return -1;
        }
        return idx;
    }

    @Requirements({"atunko:TUI_0001.27"})
    public void setBrowserHighlightIndex(int idx) {
        List<DisplayRow> rows = displayRows();
        if (rows.isEmpty()) {
            return;
        }
        browserState.setHighlightedIndex(Math.max(0, Math.min(idx, rows.size() - 1)));
    }

    @Requirements({"atunko:TUI_0001.27"})
    public void setRunHighlightIndex(int idx) {
        if (runState == null) {
            return;
        }
        List<DisplayRow> rows = runDisplayRows();
        if (rows.isEmpty()) {
            return;
        }
        runState.setHighlightedIndex(Math.max(0, Math.min(idx, rows.size() - 1)));
    }

    @Requirements({"atunko:TUI_0007"})
    private List<RecipeInfo> filterRecipes() {
        var stream = allRecipes.stream();
        if (sourceFilter != RecipeSourceFilter.ALL) {
            stream = stream.filter(r -> sourceFilter.matches(r.source()));
        }
        if (favoritesFilter != FavoritesFilter.ALL) {
            Set<String> favorites = favoritesService.favorites();
            stream = stream.filter(r -> favoritesFilter.matches(favorites.contains(r.name())));
        }
        if (!selectedTags.isEmpty()) {
            stream = stream.filter(r ->
                    r.tags().stream().anyMatch(t -> selectedTags.stream().anyMatch(st -> st.equalsIgnoreCase(t))));
        }
        if (!searchQuery.isBlank()) {
            String lowerQuery = searchQuery.toLowerCase(Locale.ROOT);
            stream = stream.filter(r -> r.name().toLowerCase(Locale.ROOT).contains(lowerQuery)
                    || r.displayName().toLowerCase(Locale.ROOT).contains(lowerQuery)
                    || (r.description() != null
                            && r.description().toLowerCase(Locale.ROOT).contains(lowerQuery))
                    || r.tags().stream()
                            .anyMatch(t -> t.toLowerCase(Locale.ROOT).contains(lowerQuery)));
        }
        return stream.toList();
    }
}
