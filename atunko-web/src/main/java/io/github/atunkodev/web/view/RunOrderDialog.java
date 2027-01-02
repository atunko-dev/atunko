package io.github.atunkodev.web.view;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.recipe.RecipeInfo;
import io.github.atunkodev.core.recipe.RecipeStep;
import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

@Requirements({"atunko:WEB_0001.10"})
public class RunOrderDialog extends Dialog {

    /** A row of the dialog: what is shown and what runs. */
    record Row(String displayName, boolean composite, RecipeEntry entry) {}

    private final List<Row> orderedRows;
    private final List<Row> originalRows;
    private final Grid<Row> orderGrid = new Grid<>();
    private final Consumer<List<RecipeEntry>> onConfirm;
    private final Runnable onCancel;
    private final Function<List<RecipeEntry>, List<RecipeStep>> flattener;
    private boolean flattened = false;

    /**
     * @param selected the recipes to run, iterated in the order to propose
     * @param toEntry what runs for a recipe
     * @param flattener takes the composites among the entries apart
     */
    public RunOrderDialog(
            Set<RecipeInfo> selected,
            Function<RecipeInfo, RecipeEntry> toEntry,
            Function<List<RecipeEntry>, List<RecipeStep>> flattener,
            boolean dryRun,
            Consumer<List<RecipeEntry>> onConfirm,
            Runnable onCancel) {
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
        this.flattener = flattener;
        this.originalRows = selected.stream()
                .map(r -> new Row(r.displayName(), r.isComposite(), toEntry.apply(r)))
                .toList();
        this.orderedRows = new ArrayList<>(originalRows);

        setHeaderTitle(dryRun ? "Review Dry Run Order" : "Review Execution Order");
        setWidth("600px");
        setCloseOnEsc(true);
        setCloseOnOutsideClick(false);

        orderGrid.setItems(orderedRows);
        orderGrid
                .addColumn(r -> orderedRows.indexOf(r) + 1)
                .setHeader("#")
                .setWidth("50px")
                .setFlexGrow(0);
        orderGrid.addColumn(Row::displayName).setHeader("Recipe");
        orderGrid
                .addColumn(r -> r.composite() ? "composite" : "leaf")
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
            // A failed attempt sets the box back, which must not reset the order.
            if (e.getValue() != flattened) {
                setFlattened(flattenToggle, e.getValue());
            }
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
            onConfirm.accept(getOrderedEntries());
        });
        confirmButton.addThemeVariants(ButtonVariant.PRIMARY);

        getFooter().add(cancelButton, confirmButton);
    }

    @Requirements({"atunko:CORE_0032"})
    private void setFlattened(Checkbox toggle, boolean flatten) {
        List<Row> rows = originalRows;
        if (flatten) {
            try {
                rows = flattener.apply(originalRows.stream().map(Row::entry).toList()).stream()
                        .map(step -> new Row(step.displayName(), false, step.entry()))
                        .toList();
            } catch (RuntimeException e) {
                toggle.setValue(false);
                toggle.setHelperText("Cannot flatten: " + e.getMessage());
                return;
            }
            toggle.setHelperText(null);
        }
        flattened = flatten;
        orderedRows.clear();
        orderedRows.addAll(rows);
        orderGrid.getDataProvider().refreshAll();
    }

    private void moveSelected(int direction) {
        orderGrid.getSelectedItems().stream().findFirst().ifPresent(selected -> {
            int index = orderedRows.indexOf(selected);
            int newIndex = index + direction;
            if (newIndex >= 0 && newIndex < orderedRows.size()) {
                orderedRows.set(index, orderedRows.get(newIndex));
                orderedRows.set(newIndex, selected);
                orderGrid.getDataProvider().refreshAll();
                orderGrid.select(selected);
            }
        });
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

    List<RecipeEntry> getOrderedEntries() {
        return orderedRows.stream().map(Row::entry).toList();
    }

    boolean isFlattened() {
        return flattened;
    }
}
