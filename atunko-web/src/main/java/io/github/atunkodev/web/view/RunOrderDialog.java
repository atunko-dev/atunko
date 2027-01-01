package io.github.atunkodev.web.view;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import io.github.atunkodev.core.recipe.RecipeInfo;
import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

@Requirements({"atunko:WEB_0001.10"})
public class RunOrderDialog extends Dialog {

    private final List<RecipeInfo> orderedRecipes;
    private final List<RecipeInfo> originalRecipes;
    private final Grid<RecipeInfo> orderGrid = new Grid<>();
    private final Consumer<List<RecipeInfo>> onConfirm;
    private final Runnable onCancel;
    private boolean flattened = false;

    /** @param selected the recipes to run, iterated in the order to propose */
    public RunOrderDialog(
            Set<RecipeInfo> selected, boolean dryRun, Consumer<List<RecipeInfo>> onConfirm, Runnable onCancel) {
        this(selected, Map.of(), dryRun, onConfirm, onCancel);
    }

    /** @param excludes by composite name, the sub-recipes that flattening it must not bring back */
    public RunOrderDialog(
            Set<RecipeInfo> selected,
            Map<String, List<String>> excludes,
            boolean dryRun,
            Consumer<List<RecipeInfo>> onConfirm,
            Runnable onCancel) {
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
        this.originalRecipes = List.copyOf(selected);
        this.orderedRecipes = new ArrayList<>(originalRecipes);

        setHeaderTitle(dryRun ? "Review Dry Run Order" : "Review Execution Order");
        setWidth("600px");
        setCloseOnEsc(true);
        setCloseOnOutsideClick(false);

        orderGrid.setItems(orderedRecipes);
        orderGrid
                .addColumn(r -> orderedRecipes.indexOf(r) + 1)
                .setHeader("#")
                .setWidth("50px")
                .setFlexGrow(0);
        orderGrid.addColumn(RecipeInfo::displayName).setHeader("Recipe");
        orderGrid
                .addColumn(r -> r.isComposite() ? "composite" : "leaf")
                .setHeader("Type")
                .setWidth("90px");
        orderGrid.setSelectionMode(Grid.SelectionMode.SINGLE);
        orderGrid.setWidthFull();

        Button upButton = new Button(VaadinIcon.ARROW_UP.create(), e -> moveSelected(-1));
        upButton.addThemeVariants(ButtonVariant.TERTIARY);
        upButton.setAriaLabel("Move up");

        Button downButton = new Button(VaadinIcon.ARROW_DOWN.create(), e -> moveSelected(1));
        downButton.addThemeVariants(ButtonVariant.TERTIARY);
        downButton.setAriaLabel("Move down");

        Checkbox flattenToggle = new Checkbox("Flatten composites");
        flattenToggle.addValueChangeListener(e -> {
            flattened = e.getValue();
            if (flattened) {
                orderedRecipes.clear();
                orderedRecipes.addAll(flatten(originalRecipes, excludes));
            } else {
                orderedRecipes.clear();
                orderedRecipes.addAll(originalRecipes);
            }
            orderGrid.getDataProvider().refreshAll();
        });

        HorizontalLayout controls = new HorizontalLayout(upButton, downButton, flattenToggle);
        controls.setAlignItems(HorizontalLayout.Alignment.CENTER);

        VerticalLayout content = new VerticalLayout(controls, orderGrid);
        content.setSizeFull();
        content.setPadding(false);
        add(content);

        Button cancelButton = new Button("Cancel", VaadinIcon.CLOSE.create(), e -> {
            close();
            onCancel.run();
        });
        cancelButton.addThemeVariants(ButtonVariant.TERTIARY);

        Button confirmButton = new Button("Confirm", VaadinIcon.CHECK.create(), e -> {
            close();
            onConfirm.accept(List.copyOf(orderedRecipes));
        });
        confirmButton.addThemeVariants(ButtonVariant.PRIMARY);

        getFooter().add(cancelButton, confirmButton);
    }

    private void moveSelected(int direction) {
        orderGrid.getSelectedItems().stream().findFirst().ifPresent(selected -> {
            int index = orderedRecipes.indexOf(selected);
            int newIndex = index + direction;
            if (newIndex >= 0 && newIndex < orderedRecipes.size()) {
                orderedRecipes.set(index, orderedRecipes.get(newIndex));
                orderedRecipes.set(newIndex, selected);
                orderGrid.getDataProvider().refreshAll();
                orderGrid.select(selected);
            }
        });
    }

    static List<RecipeInfo> flatten(List<RecipeInfo> recipes) {
        return flatten(recipes, Map.of());
    }

    @Requirements({"atunko:CORE_0008.2"})
    static List<RecipeInfo> flatten(List<RecipeInfo> recipes, Map<String, List<String>> excludes) {
        // A part of a composite with exclusions is reached through that composite, not on its own.
        Set<RecipeInfo> parts = new LinkedHashSet<>();
        for (RecipeInfo recipe : recipes) {
            if (excludes.containsKey(recipe.name())) {
                recipe.recipeList().forEach(part -> addWithParts(part, parts));
            }
        }
        LinkedHashSet<RecipeInfo> result = new LinkedHashSet<>();
        for (RecipeInfo recipe : recipes) {
            if (!parts.contains(recipe)) {
                flattenRecursive(recipe, excludes, Set.of(), result, new java.util.HashSet<>());
            }
        }
        return new ArrayList<>(result);
    }

    private static void flattenRecursive(
            RecipeInfo recipe,
            Map<String, List<String>> excludes,
            Set<String> inherited,
            LinkedHashSet<RecipeInfo> result,
            Set<RecipeInfo> visited) {
        if (inherited.contains(recipe.name()) || !visited.add(recipe)) {
            return;
        }
        if (recipe.isComposite()) {
            Set<String> excluded = new LinkedHashSet<>(inherited);
            excluded.addAll(excludes.getOrDefault(recipe.name(), List.of()));
            for (RecipeInfo child : recipe.recipeList()) {
                flattenRecursive(child, excludes, excluded, result, visited);
            }
        } else {
            result.add(recipe);
        }
    }

    /** The recipe and everything it consists of, at any depth. */
    static Set<RecipeInfo> withParts(RecipeInfo recipe) {
        Set<RecipeInfo> parts = new LinkedHashSet<>();
        addWithParts(recipe, parts);
        return parts;
    }

    private static void addWithParts(RecipeInfo recipe, Set<RecipeInfo> parts) {
        if (parts.add(recipe)) {
            recipe.recipeList().forEach(part -> addWithParts(part, parts));
        }
    }

    // --- Testability hooks ---

    List<RecipeInfo> getOrderedRecipes() {
        return List.copyOf(orderedRecipes);
    }

    boolean isFlattened() {
        return flattened;
    }
}
