package io.github.atunkodev.web.view;

import com.github.difflib.DiffUtils;
import com.github.difflib.UnifiedDiffUtils;
import com.github.difflib.patch.Patch;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.dependency.NpmPackage;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.ListItem;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.html.UnorderedList;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.virtuallist.VirtualList;
import com.vaadin.flow.data.renderer.ComponentRenderer;
import com.vaadin.flow.data.value.ValueChangeMode;
import io.github.atunkodev.core.engine.ExecutionResult;
import io.github.atunkodev.core.engine.FileChange;
import io.github.reqstool.annotations.Requirements;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * GitHub/GitLab-style diff dialog powered by diff2html.
 *
 * <p>Left panel: filterable file list (virtualized). Right panel: side-by-side diff for the
 * selected file.
 */
@NpmPackage(value = "diff2html", version = "3.4.56")
@JsModule("./diff2html-init.js")
@CssImport("diff2html/bundles/css/diff2html.min.css")
public class DiffDialog extends Dialog {

    private static final int CONTEXT_LINES = 3;

    private final List<FileChange> changes;
    private FileChange selectedChange;
    private String filterText = "";

    private final VirtualList<FileChange> fileList = new VirtualList<>();
    private final Div diffContainer = new Div();
    private final String diffContainerId =
            "diff-" + UUID.randomUUID().toString().replace("-", "");

    public DiffDialog(ExecutionResult result, boolean dryRun) {
        this.changes = deduplicateChanges(result.changes());

        setHeaderTitle(
                (dryRun ? "Dry Run Preview" : "Execution Results") + " — " + changes.size() + " file(s) changed");
        setWidth("90vw");
        setHeight("85vh");

        VerticalLayout content = new VerticalLayout();
        content.setPadding(false);
        content.setSizeFull();
        add(content);
        if (!result.warnings().isEmpty()) {
            content.add(buildWarnings(result.warnings()));
        }
        if (changes.isEmpty()) {
            content.add(new Span("No changes produced."));
        } else {
            HorizontalLayout body = buildBody();
            body.setWidthFull();
            body.setMinHeight("0");
            content.addAndExpand(body);
            selectChange(changes.get(0));
        }

        Button closeButton = new Button("Close", VaadinIcon.CLOSE.create(), e -> close());
        closeButton.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_PRIMARY);
        getFooter().add(closeButton);
    }

    // --- Layout ---

    /** What the recipes warned about; collapsible, because a run can have many. */
    @Requirements({"atunko:CORE_0024.9"})
    private static Details buildWarnings(List<String> warnings) {
        UnorderedList list = new UnorderedList();
        warnings.forEach(warning -> list.add(new ListItem(warning)));
        list.getStyle().set("max-height", "20vh").set("overflow", "auto").set("margin", "0");
        Details details = new Details(warnings.size() + " warning(s)", list);
        details.setOpened(true);
        details.setWidthFull();
        return details;
    }

    private HorizontalLayout buildBody() {
        HorizontalLayout body = new HorizontalLayout();
        body.setPadding(false);
        body.setSpacing(false);
        body.add(buildFilePanel());
        body.addAndExpand(buildDiffPanel());
        return body;
    }

    private VerticalLayout buildFilePanel() {
        VerticalLayout panel = new VerticalLayout();
        panel.setWidth("280px");
        panel.setMinWidth("280px");
        panel.setMaxWidth("280px");
        panel.setHeightFull();
        panel.setPadding(false);
        panel.setSpacing(false);
        panel.getStyle().set("border-right", "1px solid var(--lumo-contrast-20pct)");

        TextField filter = new TextField();
        filter.setPlaceholder("Filter files...");
        filter.setWidthFull();
        filter.setValueChangeMode(ValueChangeMode.EAGER);
        filter.addValueChangeListener(e -> {
            filterText = e.getValue();
            refreshFileList();
        });

        fileList.setRenderer(new ComponentRenderer<>(this::renderFileItem));
        fileList.setWidthFull();
        fileList.setHeightFull();
        refreshFileList();

        panel.add(filter);
        panel.addAndExpand(fileList);
        return panel;
    }

    private Div buildDiffPanel() {
        diffContainer.setId(diffContainerId);
        diffContainer.getStyle().set("overflow", "auto").set("height", "100%");
        return diffContainer;
    }

    // --- File list ---

    private void refreshFileList() {
        List<FileChange> filtered = changes.stream()
                .filter(c -> filterText.isBlank()
                        || c.path().toString().toLowerCase().contains(filterText.toLowerCase()))
                .toList();
        fileList.setItems(filtered);
    }

    private Div renderFileItem(FileChange change) {
        boolean selected = change.equals(selectedChange);
        String fileName = change.path().getFileName().toString();
        String dir =
                change.path().getParent() != null ? change.path().getParent().toString() : "";

        Div item = new Div();
        item.getStyle()
                .set("padding", "6px 12px")
                .set("cursor", "pointer")
                .set("border-bottom", "1px solid var(--lumo-contrast-10pct)")
                .set("border-left", selected ? "3px solid var(--lumo-primary-color)" : "3px solid transparent")
                .set("background-color", selected ? "var(--lumo-primary-color-10pct)" : "transparent");

        if (!dir.isEmpty()) {
            Div dirLabel = new Div();
            dirLabel.setText(dir);
            dirLabel.getStyle()
                    .set("font-size", "11px")
                    .set("color", "var(--lumo-secondary-text-color)")
                    .set("white-space", "nowrap")
                    .set("overflow", "hidden")
                    .set("text-overflow", "ellipsis");
            item.add(dirLabel);
        }

        Div nameLabel = new Div();
        nameLabel.setText(fileName);
        nameLabel
                .getStyle()
                .set("font-family", "monospace")
                .set("font-size", "12px")
                .set("white-space", "nowrap")
                .set("overflow", "hidden")
                .set("text-overflow", "ellipsis");
        item.add(nameLabel);

        item.addClickListener(e -> selectChange(change));
        return item;
    }

    // --- Diff rendering ---

    private void selectChange(FileChange change) {
        selectedChange = change;
        fileList.getDataProvider().refreshAll();
        String diffString = buildUnifiedDiff(change);
        UI.getCurrent()
                .getPage()
                .executeJs("window.atunkoDiff.render($0, $1, $2)", diffContainerId, diffString, "side-by-side");
    }

    static String buildUnifiedDiff(FileChange change) {
        List<String> before = splitLines(change.before());
        List<String> after = splitLines(change.after());

        String fromName = change.before() == null
                ? "/dev/null"
                : "a/" + (change.previousPath() != null ? change.previousPath() : change.path());
        String toName = change.after() == null ? "/dev/null" : "b/" + change.path();

        Patch<String> patch = DiffUtils.diff(before, after);
        List<String> lines = UnifiedDiffUtils.generateUnifiedDiff(fromName, toName, before, patch, CONTEXT_LINES);
        return String.join("\n", lines);
    }

    private static List<String> splitLines(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        return Arrays.asList(text.replace("\r\n", "\n").split("\n", -1));
    }

    /**
     * Deduplicates file changes by path, keeping the last change for each file. When multiple
     * recipes modify the same file, only the final state matters.
     */
    static List<FileChange> deduplicateChanges(List<FileChange> changes) {
        Map<String, FileChange> byPath = new LinkedHashMap<>();
        for (FileChange change : changes) {
            byPath.put(change.path().toString(), change);
        }
        return List.copyOf(byPath.values());
    }
}
