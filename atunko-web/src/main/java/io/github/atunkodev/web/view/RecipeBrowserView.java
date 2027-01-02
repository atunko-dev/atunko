package io.github.atunkodev.web.view;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.badge.Badge;
import com.vaadin.flow.component.badge.BadgeVariant;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.CheckboxGroup;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.progressbar.ProgressBar;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.splitlayout.SplitLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.treegrid.TreeGrid;
import com.vaadin.flow.data.provider.hierarchy.TreeData;
import com.vaadin.flow.data.provider.hierarchy.TreeDataProvider;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.router.Route;
import io.github.atunkodev.core.AppServices;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.config.RunConfig;
import io.github.atunkodev.core.config.RunConfigService;
import io.github.atunkodev.core.config.WorkspaceConfig;
import io.github.atunkodev.core.engine.ExecutionResult;
import io.github.atunkodev.core.engine.ProjectExecutionResult;
import io.github.atunkodev.core.engine.RecipeExecutionException;
import io.github.atunkodev.core.engine.WorkspaceExecutionEngine;
import io.github.atunkodev.core.engine.WorkspaceExecutionResult;
import io.github.atunkodev.core.project.ParsedSources;
import io.github.atunkodev.core.project.ProjectEntry;
import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.SessionHolder;
import io.github.atunkodev.core.recipe.RecipeApplicability;
import io.github.atunkodev.core.recipe.RecipeInfo;
import io.github.atunkodev.core.recipe.SortOrder;
import io.github.atunkodev.web.RecipeHolder;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import org.openrewrite.SourceFile;

@Route("")
@Requirements({"atunko:WEB_0001.1"})
public class RecipeBrowserView extends AppLayout {

    private final TreeGrid<TreeNode> treeGrid = new TreeGrid<>();
    private final Span statusBar = new Span();
    private final Span selectionCount = new Span();
    private final VerticalLayout detailPanel = new VerticalLayout();
    private final MultiSelectComboBox<String> tagFilter = new MultiSelectComboBox<>();
    private final TextField searchField = new TextField();
    private final Button dryRunButton = new Button("Dry Run", VaadinIcon.EYE.create());
    private final Button executeButton = new Button("Execute", VaadinIcon.PLAY.create());
    private final Button exportButton = new Button("Export", VaadinIcon.DOWNLOAD_ALT.create());

    private List<RecipeInfo> allRecipes;
    private String currentTextQuery = "";
    private Set<String> currentTagFilter = Set.of();
    private RecipeInfo detailRecipe;
    private CascadeSelectionHandler cascadeHandler;

    /** Selected recipes that the search or tag filter currently leaves out of the tree. */
    private final Set<RecipeInfo> hiddenSelection = new HashSet<>();

    /** The recipes that have at least one row in the tree. */
    private Set<RecipeInfo> shownRecipes = Set.of();

    private boolean inCascadeUpdate = false;
    private Map<RecipeInfo, List<RecipeInfo>> childToParents;
    private Set<RecipeInfo> coveredRecipes = Set.of();
    private SortOrder currentSortOrder = SortOrder.NAME;
    private final RunConfigService runConfigService = new RunConfigService();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final boolean workspaceMode;
    private final Map<String, Map<String, Object>> loadedOptions = new HashMap<>();
    private final Map<String, List<String>> loadedExcludes = new HashMap<>();

    /** Recipe names of the loaded run configuration, in its order. */
    private final List<String> loadedOrder = new ArrayList<>();

    private Set<ProjectEntry> selectedWorkspaceProjects = new HashSet<>();

    public RecipeBrowserView() {
        allRecipes = RecipeHolder.getRecipes();
        childToParents = RecipeCoverageUtils.buildReverseIndex(allRecipes);
        // A workspace stays one when only one of its builds could be read.
        workspaceMode = SessionHolder.getWorkspaceRoot() != null;
        if (workspaceMode) {
            selectedWorkspaceProjects = new HashSet<>(SessionHolder.getProjectEntries());
        }

        addToNavbar(buildHeader());

        VerticalLayout content = new VerticalLayout();
        content.setSizeFull();
        content.setPadding(false);
        content.setSpacing(false);
        content.getStyle().set("overflow", "hidden");

        if (workspaceMode) {
            content.add(buildWorkspacePanel());
        }
        content.add(buildSearchBar());
        content.addAndExpand(buildSplitLayout());
        content.add(buildActionBar());

        setContent(content);

        buildTreeGrid();
        buildDetailPanel();
        applyFilters();
    }

    /** The logo and the directory that runs will act on. */
    private Component buildHeader() {
        Element picture = new Element("picture");
        Element dark = new Element("source");
        dark.setAttribute("srcset", "brand/atunko-lockup-dark.svg");
        dark.setAttribute("media", "(prefers-color-scheme: dark)");
        Element logo = new Element("img");
        logo.setAttribute("src", "brand/atunko-lockup-light.svg");
        logo.setAttribute("alt", "atunko");
        logo.getClassList().add("atunko-logo");
        picture.appendChild(dark, logo);

        Path root = workspaceMode ? SessionHolder.getWorkspaceRoot() : SessionHolder.getProjectDir();
        String prefix = workspaceMode ? "Workspace: " : "Project: ";
        Span path = new Span(prefix + root.toAbsolutePath().normalize());
        path.addClassName("atunko-path");

        Div header = new Div();
        header.addClassName("atunko-header");
        header.getElement().appendChild(picture);
        header.add(path);
        return header;
    }

    @Requirements({"atunko:WEB_0001.13"})
    private Component buildSearchBar() {
        searchField.setPlaceholder("Search recipes...");
        searchField.setAriaLabel("Search recipes");
        searchField.setPrefixComponent(VaadinIcon.SEARCH.create());
        searchField.setClearButtonVisible(true);
        searchField.setValueChangeMode(ValueChangeMode.EAGER);
        searchField.addValueChangeListener(e -> {
            currentTextQuery = e.getValue();
            applyFilters();
        });

        Set<String> allTags =
                allRecipes.stream().flatMap(r -> r.tags().stream()).collect(Collectors.toCollection(TreeSet::new));
        tagFilter.setPlaceholder("Filter by tag...");
        tagFilter.setAriaLabel("Filter by tag");
        tagFilter.setItems(allTags);
        tagFilter.setWidth("16rem");
        tagFilter.addValueChangeListener(e -> {
            currentTagFilter = e.getValue();
            applyFilters();
        });

        Select<SortOrder> sortSelect = new Select<>();
        sortSelect.setItems(SortOrder.NAME, SortOrder.TAGS);
        sortSelect.setValue(SortOrder.NAME);
        sortSelect.setItemLabelGenerator(s -> switch (s) {
            case NAME -> "Sort: Name";
            case TAGS -> "Sort: Tags";
            // Not offered in the select — the web UI does not track recent executions — but the label must
            // stay honest for every SortOrder constant reaching applySortOrder(); RECENT sorts by name.
            case RECENT -> "Sort: Recent";
        });
        sortSelect.addValueChangeListener(e -> {
            currentSortOrder = e.getValue();
            applyFilters();
        });

        HorizontalLayout bar = new HorizontalLayout(searchField, tagFilter, sortSelect);
        bar.addClassName("atunko-bar");
        bar.setWidthFull();
        bar.expand(searchField);
        return bar;
    }

    private Component buildSplitLayout() {
        SplitLayout split = new SplitLayout();
        split.setSizeFull();
        split.setSplitterPosition(60);

        VerticalLayout leftPane = new VerticalLayout(buildListBar(), treeGrid);
        leftPane.setSizeFull();
        leftPane.setPadding(false);
        leftPane.setSpacing(false);
        leftPane.expand(treeGrid);

        detailPanel.addClassName("atunko-detail");
        detailPanel.setWidth("100%");
        detailPanel.setHeightFull();

        split.addToPrimary(leftPane);
        split.addToSecondary(detailPanel);
        return split;
    }

    /** What the list shows, and the actions on the selection. */
    @Requirements({"atunko:WEB_0001.14"})
    private Component buildListBar() {
        Button selectAllButton = new Button("Select All", VaadinIcon.CHECK_SQUARE_O.create(), e -> selectAllVisible());
        selectAllButton.addThemeVariants(ButtonVariant.TERTIARY, ButtonVariant.SMALL);

        Button deselectAllButton = new Button("Deselect All", VaadinIcon.THIN_SQUARE.create(), e -> {
            deselectAll();
            loadedOrder.clear();
        });
        deselectAllButton.addThemeVariants(ButtonVariant.TERTIARY, ButtonVariant.SMALL);

        statusBar.addClassName("atunko-secondary");
        HorizontalLayout bar = new HorizontalLayout(statusBar, selectAllButton, deselectAllButton);
        bar.addClassName("atunko-bar");
        bar.setWidthFull();
        bar.setAlignItems(HorizontalLayout.Alignment.CENTER);
        bar.expand(statusBar);
        return bar;
    }

    /** Configuration actions on the left, run actions on the right. Only Dry Run, which writes nothing, is primary. */
    @Requirements({
        "atunko:WEB_0001.9",
        "atunko:WEB_0001.11",
        "atunko:WEB_0001.12",
        "atunko:WEB_0001.17",
        "atunko:WEB_0005.2"
    })
    private Component buildActionBar() {
        Button loadButton = new Button("Load", VaadinIcon.UPLOAD.create(), e -> loadConfig());
        loadButton.addThemeVariants(ButtonVariant.TERTIARY);

        Button saveButton = new Button("Save", VaadinIcon.DOWNLOAD.create(), e -> saveConfig());
        saveButton.addThemeVariants(ButtonVariant.TERTIARY);

        exportButton.addThemeVariants(ButtonVariant.TERTIARY);
        exportButton.addClickListener(e -> openExportDialog());

        dryRunButton.addThemeVariants(ButtonVariant.PRIMARY);
        dryRunButton.addClickListener(e -> runRecipes(true));

        executeButton.addClickListener(e -> runRecipes(false));

        selectionCount.addClassName("atunko-secondary");
        Div spacer = new Div();
        HorizontalLayout bar = new HorizontalLayout(
                loadButton, saveButton, exportButton, spacer, selectionCount, executeButton, dryRunButton);
        bar.addClassNames("atunko-bar", "atunko-actions");
        bar.setWidthFull();
        bar.setAlignItems(HorizontalLayout.Alignment.CENTER);
        bar.expand(spacer);
        return bar;
    }

    private void updateSelectionCount() {
        Set<RecipeInfo> selected = getSelectedRecipes();
        long hidden = selected.stream().filter(r -> !shownRecipes.contains(r)).count();
        // Hidden recipes run too, so say that there are some
        selectionCount.setText(selected.size() + " selected" + (hidden == 0 ? "" : " (" + hidden + " not shown)"));
    }

    @Requirements({"atunko:WEB_0001.1", "atunko:WEB_0001.4"})
    private void buildTreeGrid() {
        treeGrid.setSizeFull();
        treeGrid.addThemeVariants(GridVariant.NO_BORDER);
        treeGrid.setSelectionMode(TreeGrid.SelectionMode.MULTI);

        treeGrid.addComponentHierarchyColumn(this::renderRecipeName)
                .setHeader("Name")
                .setFlexGrow(3)
                .setSortable(true);

        treeGrid.addColumn(node -> String.join(", ", node.recipe().tags()))
                .setHeader("Tags")
                .setFlexGrow(1)
                .setSortable(false);

        treeGrid.asMultiSelect().addSelectionListener(e -> {
            if (inCascadeUpdate || cascadeHandler == null) {
                return;
            }
            inCascadeUpdate = true;
            try {
                Set<RecipeInfo> removed =
                        e.getRemovedSelection().stream().map(TreeNode::recipe).collect(Collectors.toSet());
                e.getAddedSelection().forEach(cascadeHandler::selectNode);
                for (RecipeInfo recipe : removed) {
                    cascadeHandler.deselectItem(recipe);
                    dropHiddenCompositesOf(recipe);
                    // No longer what the loaded configuration listed, if it is checked again with a composite
                    RunOrderDialog.withParts(recipe).forEach(part -> loadedOrder.remove(part.name()));
                }
            } finally {
                inCascadeUpdate = false;
            }
            updateCoveredRecipes();
            // Follow the row the user just checked; with several at once (select all) there is no single row to show.
            if (e.getAddedSelection().size() == 1) {
                selectForDetail(e.getAddedSelection().iterator().next().recipe());
            }
        });

        // The detail panel follows the row the user moves to, independently of its checkbox.
        treeGrid.addItemClickListener(e -> selectForDetail(e.getItem().recipe()));
        treeGrid.addCellFocusListener(e -> e.getItem().ifPresent(node -> selectForDetail(node.recipe())));
    }

    /**
     * Renders the tree's name cell: the display name, plus a "covered" badge when the recipe is transitively selected
     * and an applicability badge when the recipe cannot act on the parsed source set. Inapplicable recipes are muted
     * and carry the reason as a tooltip; they stay selectable, since running them is still allowed.
     */
    @Requirements({"atunko:WEB_0003"})
    Component renderRecipeName(TreeNode node) {
        RecipeInfo recipe = node.recipe();
        RecipeApplicability applicability = applicability(recipe);
        Span name = new Span(recipe.displayName());
        List<Component> badges = new ArrayList<>();
        if (coveredRecipes.contains(recipe)) {
            Badge covered = new Badge("covered");
            covered.addThemeVariants(BadgeVariant.SMALL);
            badges.add(covered);
        }
        if (!applicability.applicable()) {
            name.addClassName("atunko-muted");
            Badge badge = new Badge(applicability.badgeLabel());
            badge.addThemeVariants(BadgeVariant.SMALL, BadgeVariant.WARNING);
            badge.getElement().setAttribute("title", applicability.reason());
            badges.add(badge);
        }
        if (badges.isEmpty()) {
            return name;
        }
        HorizontalLayout row = new HorizontalLayout(name);
        badges.forEach(row::add);
        row.setAlignItems(HorizontalLayout.Alignment.CENTER);
        row.setSpacing(true);
        if (!applicability.applicable()) {
            row.getElement().setAttribute("title", applicability.reason());
        }
        return row;
    }

    /** Applicability of {@code recipe} against the capabilities of the session's parsed source set. */
    @Requirements({"atunko:WEB_0003"})
    RecipeApplicability applicability(RecipeInfo recipe) {
        return AppServices.getRecipeApplicabilityService().applicability(recipe, AppServices.getSourceCapabilities());
    }

    private void buildDetailPanel() {
        detailPanel.add(new Span("Select a recipe to view details"));
    }

    @Requirements({"atunko:WEB_0002"})
    private Component buildWorkspacePanel() {
        List<ProjectEntry> entries = SessionHolder.getProjectEntries();

        CheckboxGroup<ProjectEntry> projectCheckboxes = new CheckboxGroup<>();
        projectCheckboxes.setLabel("Projects");
        projectCheckboxes.setItems(entries);
        projectCheckboxes.setItemLabelGenerator(
                e -> e.projectDir().getFileName().toString());
        projectCheckboxes.setValue(new HashSet<>(entries));
        projectCheckboxes.addValueChangeListener(event -> selectedWorkspaceProjects = event.getValue());

        HorizontalLayout panel = new HorizontalLayout(projectCheckboxes);
        panel.setAlignItems(HorizontalLayout.Alignment.CENTER);
        panel.setWidthFull();
        panel.addClassNames("atunko-bar", "atunko-workspace");
        return panel;
    }

    @Requirements({"atunko:WEB_0001.15"})
    private void updateCoveredRecipes() {
        if (cascadeHandler == null) {
            return;
        }
        coveredRecipes = RecipeCoverageUtils.computeCovered(getSelectedRecipes());
        treeGrid.getDataProvider().refreshAll();
        updateSelectionCount();
    }

    @Requirements({"atunko:WEB_0001.21"})
    private void applyFilters() {
        Set<RecipeInfo> selected = getSelectedRecipes();
        List<RecipeInfo> filtered = RecipeFilter.filter(allRecipes, currentTextQuery, currentTagFilter).stream()
                .sorted(currentSortOrder.comparator())
                .toList();

        TreeData<TreeNode> treeData = new TreeData<>();
        Map<RecipeInfo, List<TreeNode>> recipeToNodes = new HashMap<>();
        Map<TreeNode, TreeNode> parentMap = new HashMap<>();
        Map<TreeNode, List<TreeNode>> childrenMap = new HashMap<>();

        for (RecipeInfo recipe : filtered) {
            TreeNode rootNode = new TreeNode(recipe, recipe.name());
            treeData.addItem(null, rootNode);
            recipeToNodes.computeIfAbsent(recipe, k -> new ArrayList<>()).add(rootNode);

            Set<RecipeInfo> ancestors = new HashSet<>();
            ancestors.add(recipe);
            addChildren(rootNode, recipe, treeData, recipeToNodes, parentMap, childrenMap, ancestors);
        }

        // The new tree has new rows: check those of the recipes selected before, exactly, without cascading
        inCascadeUpdate = true;
        try {
            treeGrid.deselectAll();
            treeGrid.setDataProvider(new TreeDataProvider<>(treeData));
            cascadeHandler = new CascadeSelectionHandler(treeGrid, recipeToNodes, parentMap, childrenMap);
            shownRecipes = recipeToNodes.keySet();
            selected.forEach(
                    recipe -> recipeToNodes.getOrDefault(recipe, List.of()).forEach(treeGrid::select));
        } finally {
            inCascadeUpdate = false;
        }
        hiddenSelection.clear();
        selected.stream().filter(r -> !shownRecipes.contains(r)).forEach(hiddenSelection::add);
        statusBar.setText("Showing " + filtered.size() + (filtered.size() == 1 ? " recipe" : " recipes"));
        updateCoveredRecipes();
    }

    private void addChildren(
            TreeNode parentNode,
            RecipeInfo parent,
            TreeData<TreeNode> treeData,
            Map<RecipeInfo, List<TreeNode>> recipeToNodes,
            Map<TreeNode, TreeNode> parentMap,
            Map<TreeNode, List<TreeNode>> childrenMap,
            Set<RecipeInfo> ancestors) {
        if (!parent.isComposite()) {
            return;
        }
        List<TreeNode> children = new ArrayList<>();
        Set<String> addedChildPaths = new HashSet<>();
        for (RecipeInfo child : parent.recipeList()) {
            if (ancestors.contains(child)) {
                continue;
            }
            String childPath = parentNode.path() + "/" + child.name();
            if (!addedChildPaths.add(childPath)) {
                continue;
            }
            TreeNode childNode = new TreeNode(child, childPath);
            treeData.addItem(parentNode, childNode);
            recipeToNodes.computeIfAbsent(child, k -> new ArrayList<>()).add(childNode);
            parentMap.put(childNode, parentNode);
            children.add(childNode);

            ancestors.add(child);
            addChildren(childNode, child, treeData, recipeToNodes, parentMap, childrenMap, ancestors);
            ancestors.remove(child);
        }
        if (!children.isEmpty()) {
            childrenMap.put(parentNode, children);
        }
    }

    @Requirements({"atunko:WEB_0001.9", "atunko:WEB_0001.10"})
    void runRecipes(boolean dryRun) {
        if (AppServices.getEngine() == null || AppServices.getSourceParser() == null) {
            return;
        }
        Set<RecipeInfo> selected = withoutParts(orderedSelection());
        if (selected.isEmpty()) {
            Notification.show("No recipes selected", 3000, Notification.Position.MIDDLE);
            return;
        }

        dryRunButton.setEnabled(false);
        executeButton.setEnabled(false);

        Runnable onCancel = () -> {
            dryRunButton.setEnabled(true);
            executeButton.setEnabled(true);
        };

        new RunOrderDialog(
                        selected,
                        this::toEntry,
                        entries -> AppServices.getEngine().flatten(entries),
                        dryRun,
                        ordered -> executeRecipes(ordered, dryRun),
                        onCancel)
                .open();
    }

    private void executeRecipes(List<RecipeEntry> entries, boolean dryRun) {
        if (workspaceMode) {
            executeWorkspace(entries, dryRun);
        } else {
            executeSingleProject(entries, dryRun);
        }
    }

    @Requirements({"atunko:WEB_0004", "atunko:WEB_0001.20"})
    private void executeSingleProject(List<RecipeEntry> entries, boolean dryRun) {
        Dialog progressDialog = new Dialog();
        progressDialog.setCloseOnEsc(false);
        progressDialog.setCloseOnOutsideClick(false);
        progressDialog.setHeaderTitle(dryRun ? "Running Dry Run..." : "Executing Recipes...");
        ProgressBar bar = new ProgressBar();
        bar.setIndeterminate(true);
        bar.setWidth("300px");
        VerticalLayout progressContent = new VerticalLayout(new Span(entries.size() + " recipe(s) selected"), bar);
        progressContent.setAlignItems(VerticalLayout.Alignment.CENTER);
        progressDialog.add(progressContent);
        progressDialog.open();

        UI ui = UI.getCurrent();

        executor.submit(() -> {
            try {
                // The project scan is deferred to the first run, so it happens here — inside the
                // progress dialog — rather than at startup; a failure lands in the catch below,
                // which leaves the view usable and lets the next run retry the scan.
                try {
                    SessionHolder.ensureScanned();
                } catch (RuntimeException scanEx) {
                    throw new IllegalStateException("Project scan failed: " + describe(scanEx), scanEx);
                }
                ProjectInfo projectInfo = SessionHolder.getProjectInfo();
                Path projectDir = SessionHolder.getProjectDir();
                ParsedSources parsed = AppServices.getSourceCache()
                        .get(projectDir, projectInfo != null ? projectInfo : ProjectInfo.ofDirectory(projectDir, null));
                AppServices.setSourceCapabilities(parsed.capabilities());
                List<SourceFile> sources = parsed.sources();

                // A failed recipe fails the whole run, so nothing is written — as in the CLI and the TUI.
                ProjectInfo parsedInfo = AppServices.getSourceCache()
                        .parsedWith(
                                projectDir,
                                projectInfo != null ? projectInfo : ProjectInfo.ofDirectory(projectDir, null));
                ExecutionResult combined = AppServices.getEngine()
                        .execute(entries, sources)
                        .withWarnings(parsedInfo.sourceWarnings(projectDir))
                        .orThrow();

                if (!dryRun && AppServices.getChangeApplier() != null) {
                    AppServices.getChangeApplier().apply(projectDir, combined.changes());
                }

                ui.access(() -> {
                    progressDialog.close();
                    new DiffDialog(combined, dryRun).open();
                    dryRunButton.setEnabled(true);
                    executeButton.setEnabled(true);
                });
            } catch (Exception e) {
                ui.access(() -> {
                    progressDialog.close();
                    Notification.show("Error: " + e.getMessage(), 5000, Notification.Position.MIDDLE);
                    // A failed run still shows what its recipes warned about, with no changes.
                    if (e instanceof RecipeExecutionException failure
                            && !failure.warnings().isEmpty()) {
                        new DiffDialog(new ExecutionResult(List.of(), List.of(), failure.warnings()), dryRun).open();
                    }
                    dryRunButton.setEnabled(true);
                    executeButton.setEnabled(true);
                });
            }
        });
    }

    private static String describe(Throwable e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    @Requirements({"atunko:WEB_0002.1", "atunko:WEB_0002.2"})
    private void executeWorkspace(List<RecipeEntry> entries, boolean dryRun) {
        List<ProjectEntry> projectsToRun = new ArrayList<>(selectedWorkspaceProjects);
        if (projectsToRun.isEmpty()) {
            List<String> warnings = SessionHolder.getWorkspaceWarnings();
            boolean noneReadable = SessionHolder.getProjectEntries().isEmpty() && !warnings.isEmpty();
            Notification.show(
                    noneReadable ? String.join("; ", warnings) : "No projects selected",
                    noneReadable ? 10000 : 3000,
                    Notification.Position.MIDDLE);
            dryRunButton.setEnabled(true);
            executeButton.setEnabled(true);
            return;
        }

        Dialog progressDialog = new Dialog();
        progressDialog.setCloseOnEsc(false);
        progressDialog.setCloseOnOutsideClick(false);
        progressDialog.setHeaderTitle(dryRun ? "Running Dry Run..." : "Executing Recipes...");
        ProgressBar bar = new ProgressBar();
        bar.setIndeterminate(true);
        bar.setWidth("300px");
        Span statusSpan = new Span("Preparing...");
        VerticalLayout progressContent = new VerticalLayout(statusSpan, bar);
        progressContent.setAlignItems(VerticalLayout.Alignment.CENTER);
        progressDialog.add(progressContent);
        progressDialog.open();

        UI ui = UI.getCurrent();
        WorkspaceExecutionEngine workspaceEngine =
                new WorkspaceExecutionEngine(AppServices.getEngine(), AppServices.getSourceCache());
        int total = projectsToRun.size();

        executor.submit(() -> {
            try {
                List<ProjectExecutionResult> allResults = new ArrayList<>();

                for (int i = 0; i < total; i++) {
                    ProjectEntry entry = projectsToRun.get(i);
                    String projectName = entry.projectDir().getFileName().toString();
                    int current = i + 1;
                    ui.access(() -> statusSpan.setText("Project " + current + "/" + total + ": " + projectName));

                    ProjectExecutionResult projectResult = workspaceEngine.executeProject(entries, entry);
                    if (!dryRun && AppServices.getChangeApplier() != null && projectResult.succeeded()) {
                        try {
                            AppServices.getChangeApplier()
                                    .apply(
                                            entry.projectDir(),
                                            projectResult.result().changes());
                        } catch (RuntimeException ex) {
                            projectResult = new ProjectExecutionResult(entry, null, ex);
                        }
                    }
                    allResults.add(projectResult);
                }

                WorkspaceExecutionResult wsResult = new WorkspaceExecutionResult(allResults);

                ui.access(() -> {
                    progressDialog.close();
                    new WorkspaceResultsDialog(wsResult, dryRun).open();
                    if (wsResult.hasFailures()) {
                        Notification.show(
                                wsResult.failureCount() + " project(s) failed", 5000, Notification.Position.MIDDLE);
                    }
                    dryRunButton.setEnabled(true);
                    executeButton.setEnabled(true);
                });
            } catch (Exception e) {
                ui.access(() -> {
                    progressDialog.close();
                    Notification.show("Error: " + e.getMessage(), 5000, Notification.Position.MIDDLE);
                    dryRunButton.setEnabled(true);
                    executeButton.setEnabled(true);
                });
            }
        });
    }

    // --- Testability hooks ---

    public List<RecipeInfo> getVisibleRecipes() {
        return RecipeFilter.filter(allRecipes, currentTextQuery, currentTagFilter).stream()
                .sorted(currentSortOrder.comparator())
                .toList();
    }

    @Requirements({"atunko:WEB_0001.2"})
    public void applyTextFilter(String query) {
        currentTextQuery = query;
        applyFilters();
    }

    @Requirements({"atunko:WEB_0001.2"})
    public void applyTagFilter(Set<String> tags) {
        currentTagFilter = tags;
        applyFilters();
    }

    @Requirements({"atunko:WEB_0001.6", "atunko:WEB_0001.16"})
    public void selectForDetail(RecipeInfo recipe) {
        detailRecipe = recipe;
        detailPanel.removeAll();
        detailPanel.add(new H3(recipe.displayName()));
        detailPanel.add(new Paragraph(recipe.description()));
        Span tags = new Span("Tags: " + String.join(", ", recipe.tags()));
        tags.addClassName("atunko-secondary");
        detailPanel.add(tags);
        RecipeApplicability recipeApplicability = applicability(recipe);
        if (!recipeApplicability.applicable()) {
            Span reason = new Span("Applicability: " + recipeApplicability.reason());
            reason.addClassName("atunko-error");
            detailPanel.add(reason);
        }
        if (recipe.isComposite()) {
            detailPanel.add(new Span("Recipe List:"));
            recipe.recipeList().forEach(child -> detailPanel.add(new Span("• " + child.displayName())));
        }
        List<RecipeInfo> parents = childToParents.getOrDefault(recipe, List.of());
        if (!parents.isEmpty()) {
            String parentNames = parents.stream().map(RecipeInfo::displayName).collect(Collectors.joining(", "));
            detailPanel.add(new Span("Included in: " + parentNames));
        }
    }

    public RecipeInfo getDetailPanelRecipe() {
        return detailRecipe;
    }

    public TreeGrid<TreeNode> getTreeGrid() {
        return treeGrid;
    }

    public CascadeSelectionHandler getCascadeHandler() {
        return cascadeHandler;
    }

    /** Everything selected, whether or not the search and tag filter show it. */
    public Set<RecipeInfo> getSelectedRecipes() {
        Set<RecipeInfo> selected = new HashSet<>(hiddenSelection);
        if (cascadeHandler != null) {
            selected.addAll(cascadeHandler.getSelectedItems());
        }
        return selected;
    }

    /**
     * A hidden composite would still run a recipe that was just unchecked, so it is no longer selected. That goes for
     * what the unchecked recipe consists of, too.
     */
    private void dropHiddenCompositesOf(RecipeInfo unchecked) {
        Deque<RecipeInfo> pending = new ArrayDeque<>(RunOrderDialog.withParts(unchecked));
        Set<RecipeInfo> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            for (RecipeInfo parent : childToParents.getOrDefault(pending.pop(), List.of())) {
                if (seen.add(parent)) {
                    hiddenSelection.remove(parent);
                    pending.add(parent);
                }
            }
        }
    }

    public Button getExportButton() {
        return exportButton;
    }

    public Button getDryRunButton() {
        return dryRunButton;
    }

    public Button getExecuteButton() {
        return executeButton;
    }

    public Set<RecipeInfo> getCoveredRecipes() {
        return coveredRecipes;
    }

    @Requirements({"atunko:WEB_0001.14"})
    public void selectAllVisible() {
        if (cascadeHandler == null) {
            return;
        }
        inCascadeUpdate = true;
        try {
            for (RecipeInfo recipe : getVisibleRecipes()) {
                cascadeHandler.selectItem(recipe);
            }
        } finally {
            inCascadeUpdate = false;
        }
        updateCoveredRecipes();
    }

    @Requirements({"atunko:WEB_0001.14"})
    public void deselectAll() {
        if (cascadeHandler == null) {
            return;
        }
        hiddenSelection.clear();
        inCascadeUpdate = true;
        try {
            for (RecipeInfo recipe : Set.copyOf(cascadeHandler.getSelectedItems())) {
                cascadeHandler.deselectItem(recipe);
            }
        } finally {
            inCascadeUpdate = false;
        }
        updateCoveredRecipes();
    }

    @Requirements({"atunko:WEB_0001.11", "atunko:WEB_0002.4"})
    void saveConfig() {
        if (cascadeHandler == null) {
            return;
        }
        Set<RecipeInfo> selected = orderedSelection();
        if (selected.isEmpty()) {
            Notification.show("No recipes selected", 3000, Notification.Position.MIDDLE);
            return;
        }

        Dialog nameDialog = new Dialog();
        nameDialog.setHeaderTitle("Save Run Configuration");
        TextField nameField = new TextField("Name");
        nameField.setWidthFull();
        nameDialog.add(nameField);

        Button cancelButton = new Button("Cancel", e -> nameDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);
        Button confirmButton = new Button("Save", e -> {
            String name = nameField.getValue().trim();
            if (name.isEmpty()) {
                Notification.show("Name is required", 3000, Notification.Position.MIDDLE);
                return;
            }
            if (!RunConfigService.isValidName(name)) {
                Notification.show("A name can't contain / or \\", 3000, Notification.Position.MIDDLE);
                return;
            }
            try {
                Path baseDir = workspaceMode && SessionHolder.getWorkspaceRoot() != null
                        ? SessionHolder.getWorkspaceRoot()
                        : SessionHolder.getProjectDir();
                Path runsDir = baseDir.resolve("atunko/runs");
                Files.createDirectories(runsDir);
                Path file = runsDir.resolve(name + ".yaml");
                List<RecipeEntry> entries = toEntries(selected);
                RunConfig config;
                if (workspaceMode && SessionHolder.getWorkspaceRoot() != null) {
                    WorkspaceConfig wsConfig =
                            new WorkspaceConfig(SessionHolder.getWorkspaceRoot().toString());
                    config = new RunConfig(null, wsConfig, entries);
                } else {
                    config = new RunConfig(entries);
                }
                runConfigService.save(config, file);
                nameDialog.close();
                Notification.show("Saved: " + file.getFileName(), 3000, Notification.Position.MIDDLE);
            } catch (IOException ex) {
                Notification.show("Save failed: " + ex.getMessage(), 5000, Notification.Position.MIDDLE);
            }
        });
        confirmButton.addThemeVariants(ButtonVariant.PRIMARY);
        nameDialog.getFooter().add(cancelButton, confirmButton);
        nameDialog.open();
    }

    /** The file name without its suffix, unless a {@code .yml} and a {@code .yaml} file share that name. */
    static String runLabel(Path file, List<Path> files) {
        String name = file.getFileName().toString();
        String base = name.replaceFirst("\\.ya?ml$", "");
        boolean shared = files.stream()
                        .map(f -> f.getFileName().toString().replaceFirst("\\.ya?ml$", ""))
                        .filter(base::equals)
                        .count()
                > 1;
        return shared ? name : base;
    }

    @Requirements({"atunko:WEB_0001.12", "atunko:WEB_0002.4"})
    void loadConfig() {
        Path baseDir = workspaceMode && SessionHolder.getWorkspaceRoot() != null
                ? SessionHolder.getWorkspaceRoot()
                : SessionHolder.getProjectDir();
        Path runsDir = baseDir.resolve("atunko/runs");
        if (!Files.isDirectory(runsDir)) {
            Notification.show("No saved runs found", 3000, Notification.Position.MIDDLE);
            return;
        }

        List<Path> yamlFiles;
        try {
            yamlFiles = runConfigService.list(runsDir);
        } catch (IOException ex) {
            Notification.show("Failed to list runs: " + ex.getMessage(), 5000, Notification.Position.MIDDLE);
            return;
        }
        if (yamlFiles.isEmpty()) {
            Notification.show("No saved runs found", 3000, Notification.Position.MIDDLE);
            return;
        }

        Dialog pickerDialog = new Dialog();
        pickerDialog.setHeaderTitle("Load Run Configuration");

        Select<Path> fileSelect = new Select<>();
        fileSelect.setItems(yamlFiles);
        fileSelect.setItemLabelGenerator(p -> runLabel(p, yamlFiles));
        fileSelect.setWidthFull();
        pickerDialog.add(fileSelect);

        Button cancelButton = new Button("Cancel", e -> pickerDialog.close());
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);
        Button confirmButton = new Button("Load", e -> {
            Path selected = fileSelect.getValue();
            if (selected == null) {
                Notification.show("Select a configuration", 3000, Notification.Position.MIDDLE);
                return;
            }
            try {
                RunConfig config = runConfigService.load(selected);
                applyRunConfig(config);
                pickerDialog.close();
                Notification.show("Loaded: " + runLabel(selected, yamlFiles), 3000, Notification.Position.MIDDLE);
            } catch (IOException ex) {
                Notification.show("Load failed: " + ex.getMessage(), 5000, Notification.Position.MIDDLE);
            }
        });
        confirmButton.addThemeVariants(ButtonVariant.PRIMARY);
        pickerDialog.getFooter().add(cancelButton, confirmButton);
        pickerDialog.open();
    }

    @Requirements({"atunko:WEB_0001.17"})
    void openExportDialog() {
        if (cascadeHandler == null) {
            return;
        }
        new ExportConfigDialog(withoutParts(orderedSelection()), loadedOptions, loadedExcludes).open();
    }

    /**
     * The selected recipes: those of the loaded run configuration first and in its order, as the CLI and the TUI run
     * them, then the others by display name.
     */
    @Requirements({"atunko:WEB_0001.19"})
    Set<RecipeInfo> orderedSelection() {
        Comparator<RecipeInfo> loaded = Comparator.comparingInt(r -> {
            int index = loadedOrder.indexOf(r.name());
            return index < 0 ? Integer.MAX_VALUE : index;
        });
        return getSelectedRecipes().stream()
                .sorted(loaded.thenComparing(RecipeInfo::displayName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(RecipeInfo::name))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @Requirements({"atunko:WEB_0001.18"})
    void applyRunConfig(RunConfig config) {
        loadedOptions.clear();
        loadedExcludes.clear();
        loadedOrder.clear();
        config.recipes().forEach(entry -> loadedOrder.add(entry.name()));
        for (RecipeEntry entry : config.recipes()) {
            if (entry.options() != null && !entry.options().isEmpty()) {
                loadedOptions.put(entry.name(), entry.options());
            }
            if (entry.exclude() != null && !entry.exclude().isEmpty()) {
                loadedExcludes.put(entry.name(), entry.exclude());
            }
        }
        Map<String, RecipeInfo> recipeLookup = buildRecipeNameLookup();
        deselectAll();

        inCascadeUpdate = true;
        try {
            for (RecipeEntry entry : config.recipes()) {
                RecipeInfo recipe = recipeLookup.get(entry.name());
                if (recipe != null) {
                    cascadeHandler.selectItem(recipe);
                    selectHidden(recipe);
                }
            }
        } finally {
            inCascadeUpdate = false;
        }
        updateCoveredRecipes();
    }

    /** Selects what {@link CascadeSelectionHandler#selectItem} cannot, for want of a row. */
    private void selectHidden(RecipeInfo recipe) {
        if (!shownRecipes.contains(recipe) && hiddenSelection.add(recipe)) {
            recipe.recipeList().forEach(this::selectHidden);
        }
    }

    /**
     * The recipes together with the options and exclusions of the loaded run configuration; there is no editor for
     * either here.
     */
    @Requirements({"atunko:WEB_0001.18", "atunko:CORE_0008.2"})
    List<RecipeEntry> toEntries(Collection<RecipeInfo> recipes) {
        return withoutParts(recipes).stream().map(this::toEntry).toList();
    }

    private RecipeEntry toEntry(RecipeInfo recipe) {
        return new RecipeEntry(recipe.name(), loadedOptions.get(recipe.name()), loadedExcludes.get(recipe.name()));
    }

    /**
     * Selecting a composite also selects what it consists of. Running those separately as well would run them without
     * the options the composite gives them, and would run what it excludes, so only the composite is run. A part that
     * the loaded run configuration lists is kept.
     */
    @Requirements({"atunko:WEB_0001.22"})
    private Set<RecipeInfo> withoutParts(Collection<RecipeInfo> recipes) {
        Set<RecipeInfo> parts = new HashSet<>();
        for (RecipeInfo recipe : recipes) {
            recipe.recipeList().forEach(part -> parts.addAll(RunOrderDialog.withParts(part)));
        }
        return recipes.stream()
                .filter(r -> !parts.contains(r) || loadedOrder.contains(r.name()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<String, RecipeInfo> buildRecipeNameLookup() {
        Map<String, RecipeInfo> lookup = new HashMap<>();
        for (RecipeInfo recipe : allRecipes) {
            addToLookup(recipe, lookup);
        }
        return lookup;
    }

    private void addToLookup(RecipeInfo recipe, Map<String, RecipeInfo> lookup) {
        lookup.putIfAbsent(recipe.name(), recipe);
        for (RecipeInfo child : recipe.recipeList()) {
            if (!lookup.containsKey(child.name())) {
                addToLookup(child, lookup);
            }
        }
    }

    @Requirements({"atunko:WEB_0001.13"})
    public void applySortOrder(SortOrder order) {
        currentSortOrder = order;
        applyFilters();
    }
}
