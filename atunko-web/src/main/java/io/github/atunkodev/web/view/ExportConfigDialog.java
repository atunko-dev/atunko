package io.github.atunkodev.web.view;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.radiobutton.RadioButtonGroup;
import com.vaadin.flow.component.textfield.TextArea;
import io.github.atunkodev.core.config.ConfigExportService;
import io.github.atunkodev.core.config.ConfigExportService.ExportMode;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.config.RunConfig;
import io.github.atunkodev.core.recipe.RecipeInfo;
import io.github.reqstool.annotations.Requirements;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Requirements({"atunko:WEB_0001.17"})
public class ExportConfigDialog extends Dialog {

    enum ExportFormat {
        GRADLE,
        MAVEN
    }

    private final ConfigExportService exportService = new ConfigExportService();
    private final Set<RecipeInfo> selectedRecipes;
    private final Map<String, Map<String, Object>> options;
    private final Map<String, List<String>> excludes;
    final RadioButtonGroup<ExportFormat> formatSelector;
    final RadioButtonGroup<ExportMode> modeSelector;
    final TextArea snippetArea;
    final Button copyButton;

    public ExportConfigDialog(Set<RecipeInfo> selectedRecipes) {
        this(selectedRecipes, Map.of());
    }

    /**
     * Exports the selected recipes with their options.
     *
     * @param options configured options by recipe name
     */
    public ExportConfigDialog(Set<RecipeInfo> selectedRecipes, Map<String, Map<String, Object>> options) {
        this(selectedRecipes, options, Map.of());
    }

    public ExportConfigDialog(
            Set<RecipeInfo> selectedRecipes,
            Map<String, Map<String, Object>> options,
            Map<String, List<String>> excludes) {
        this.excludes = excludes;
        this.options = Map.copyOf(options);
        // Not Set.copyOf: the recipes are exported in the order given.
        this.selectedRecipes = Collections.unmodifiableSet(new LinkedHashSet<>(selectedRecipes));

        setHeaderTitle("Export Configuration");
        setWidth("650px");
        setCloseOnEsc(true);
        setCloseOnOutsideClick(true);

        formatSelector = new RadioButtonGroup<>();
        formatSelector.setLabel("Build tool");
        formatSelector.setItems(ExportFormat.GRADLE, ExportFormat.MAVEN);
        formatSelector.setValue(ExportFormat.GRADLE);
        formatSelector.setItemLabelGenerator(f -> f == ExportFormat.GRADLE ? "Gradle" : "Maven");

        modeSelector = new RadioButtonGroup<>();
        modeSelector.setLabel("Output");
        modeSelector.setItems(ExportMode.MINIMAL, ExportMode.FULL);
        modeSelector.setValue(ExportMode.MINIMAL);
        modeSelector.setItemLabelGenerator(
                m -> m == ExportMode.MINIMAL ? "Minimal (snippet)" : "Full (standalone file)");

        snippetArea = new TextArea();
        snippetArea.setWidthFull();
        snippetArea.setReadOnly(true);
        snippetArea.setMinHeight("220px");

        copyButton = new Button("Copy to Clipboard", VaadinIcon.COPY.create());
        copyButton.addThemeVariants(ButtonVariant.PRIMARY);

        if (this.selectedRecipes.isEmpty()) {
            snippetArea.setValue("No recipes selected.");
            snippetArea.setEnabled(false);
            copyButton.setEnabled(false);
            formatSelector.setEnabled(false);
            modeSelector.setEnabled(false);
        } else {
            updateSnippet();
            formatSelector.addValueChangeListener(e -> updateSnippet());
            modeSelector.addValueChangeListener(e -> updateSnippet());
            copyButton.addClickListener(e -> {
                String text = snippetArea.getValue();
                UI.getCurrent().getPage().executeJs("navigator.clipboard.writeText($0)", text);
                Notification.show("Copied to clipboard", 2000, Notification.Position.BOTTOM_START);
            });
        }

        HorizontalLayout selectors = new HorizontalLayout(formatSelector, modeSelector);
        add(new VerticalLayout(selectors, snippetArea));

        Button closeButton = new Button("Close", VaadinIcon.CLOSE.create());
        closeButton.addThemeVariants(ButtonVariant.TERTIARY);
        closeButton.addClickListener(e -> close());

        getFooter().add(new HorizontalLayout(closeButton, copyButton));
    }

    private void updateSnippet() {
        List<RecipeEntry> entries = selectedRecipes.stream()
                .map(r -> new RecipeEntry(r.name(), options.get(r.name()), excludes.get(r.name())))
                .toList();
        RunConfig config = new RunConfig(entries);
        ExportMode mode = modeSelector.getValue();
        try {
            snippetArea.setValue(
                    formatSelector.getValue() == ExportFormat.GRADLE
                            ? exportService.exportToGradle(config, mode)
                            : exportService.exportToMaven(config, mode));
        } catch (IllegalArgumentException e) {
            // A configuration the build plugins cannot express, such as one that excludes sub-recipes.
            snippetArea.setValue("Cannot export: " + e.getMessage());
        }
    }
}
