package io.github.atunkodev.tui.view;

import static dev.tamboui.toolkit.Toolkit.column;
import static dev.tamboui.toolkit.Toolkit.list;
import static dev.tamboui.toolkit.Toolkit.richTextArea;
import static dev.tamboui.toolkit.Toolkit.text;

import dev.tamboui.layout.Constraint;
import dev.tamboui.layout.Rect;
import dev.tamboui.terminal.Frame;
import dev.tamboui.toolkit.element.Element;
import dev.tamboui.toolkit.element.RenderContext;
import dev.tamboui.toolkit.element.Size;
import dev.tamboui.toolkit.element.StyledElement;
import dev.tamboui.toolkit.event.EventResult;
import dev.tamboui.tui.event.MouseEvent;
import dev.tamboui.tui.event.MouseEventKind;
import io.github.atunkodev.core.engine.ProjectExecutionResult;
import io.github.atunkodev.core.engine.WorkspaceExecutionResult;
import io.github.atunkodev.core.project.SessionHolder;
import io.github.atunkodev.tui.TuiController;
import io.github.atunkodev.tui.shell.AtunkoBindings;
import io.github.atunkodev.tui.shell.KeyHint;
import io.github.atunkodev.tui.shell.TuiView;
import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

@Requirements({"atunko:TUI_0001.8", "atunko:TUI_0001.9", "atunko:TUI_0002.4"})
public final class ExecutionResultsView implements TuiView {

    private static final int MAX_WARNING_ROWS = 10;
    private static final int WARNING_PAGE = 5;

    @Override
    public String id() {
        return "execution-results";
    }

    @Override
    public String title(TuiController controller) {
        if (controller.executionError().isPresent()) {
            return "Execution Failed";
        }
        if (controller.lastWorkspaceResult() != null) {
            return controller.lastRunWasDryRun() ? "Dry-Run Preview" : "Workspace Results";
        }
        return controller.lastRunWasDryRun() ? "Dry-Run Preview" : "Execution Results";
    }

    @Override
    public String status(TuiController c) {
        if (c.executionError().isPresent()) {
            return "execution failed | 0 file(s) changed";
        }
        if (c.lastWorkspaceResult() != null) {
            WorkspaceExecutionResult ws = c.lastWorkspaceResult();
            long failures = ws.failureCount();
            return ws.totalChanges() + " change(s)" + (failures > 0 ? ", " + failures + " failure(s)" : "")
                    + warningCount(c);
        }
        return c.executionResult()
                .map(r -> r.changes().size() + " file(s) " + (c.lastRunWasDryRun() ? "would change" : "changed")
                        + warningCount(c))
                .orElse("no results");
    }

    @Override
    public List<KeyHint> keyHints(TuiController c) {
        return AtunkoBindings.hintsFor(actions(c));
    }

    @Override
    public List<HelpOverlay.Section> helpSections() {
        return AtunkoBindings.helpSections(
                AtunkoBindings.MOVE, AtunkoBindings.OPEN_DIFF, AtunkoBindings.SCROLL_WARNINGS, AtunkoBindings.BACK);
    }

    private static String[] actions(TuiController c) {
        List<String> actions = new ArrayList<>();
        if (c.executionResult().map(r -> !r.changes().isEmpty()).orElse(false)) {
            actions.add(AtunkoBindings.MOVE);
            actions.add(AtunkoBindings.OPEN_DIFF);
        }
        if (!warnings(c).isEmpty()) {
            actions.add(AtunkoBindings.SCROLL_WARNINGS);
        }
        actions.add(AtunkoBindings.BACK);
        return actions.toArray(String[]::new);
    }

    @Override
    public EventResult handleKey(TuiController c, dev.tamboui.tui.event.KeyEvent event) {
        return handleKeyEvent(c, event);
    }

    @Override
    public EventResult handleMouse(TuiController c, MouseEvent event) {
        return handleMouseEvent(c, event);
    }

    @Override
    public StyledElement<?> renderContent(TuiController c) {
        StyledElement<?> outcome = c.executionError()
                .<StyledElement<?>>map(
                        error -> list(List.of(error)).title("Error").addClass("panel", "error-message"))
                .orElseGet(() -> renderResults(c));
        List<String> warnings = warnings(c);
        if (warnings.isEmpty()) {
            return outcome;
        }
        int rows = Math.min(wrap(warnings, c.warningWidth()).size(), MAX_WARNING_ROWS) + 2;
        return column(outcome.constraint(Constraint.fill()), new WarningsPanel(c, warnings, Constraint.length(rows)));
    }

    /** The warnings, wrapped to the width they are drawn at, so that paging moves by rows seen on screen. */
    private record WarningsPanel(TuiController controller, List<String> warnings, Constraint constraint)
            implements Element {

        @Override
        public void render(Frame frame, Rect area, RenderContext context) {
            controller.warningWidth(area.width() - 2);
            List<String> lines = wrap(warnings, controller.warningWidth());
            // Scrolled by leaving rows out: a text area rebuilt every frame cannot be told to scroll.
            int first = Math.min(controller.warningScroll(), lines.size() - 1);
            String title = first == 0 ? "Warnings" : "Warnings (line " + (first + 1) + " of " + lines.size() + ")";
            context.renderChild(
                    richTextArea(String.join("\n", lines.subList(first, lines.size())))
                            .title(title)
                            .addClass("panel", "warning"),
                    frame,
                    area);
        }

        @Override
        public Size preferredSize(int availableWidth, int availableHeight, RenderContext context) {
            return Size.UNKNOWN;
        }
    }

    private static StyledElement<?> renderResults(TuiController c) {
        if (c.lastWorkspaceResult() != null) {
            List<String> rows = c.lastWorkspaceResult().results().stream()
                    .map(ExecutionResultsView::formatProjectRow)
                    .toList();
            return list(rows).title("Project Results").addClass("panel").autoScroll();
        }
        return c.executionResult()
                .<StyledElement<?>>map(result -> list(result.changes().stream()
                                .map(change -> change.path().toString())
                                .toList())
                        .selected(c.selectedFileIndex())
                        .title("Changed Files")
                        .addClass("panel")
                        .autoScroll())
                .orElseGet(() -> column(text("No results")));
    }

    /** The warnings of the run shown; in a workspace run each starts with the name of its project. */
    @Requirements({"atunko:CORE_0024.9"})
    private static List<String> warnings(TuiController c) {
        if (c.executionError().isPresent()) {
            return c.errorWarnings();
        }
        if (c.lastWorkspaceResult() != null) {
            return Stream.concat(
                            SessionHolder.getWorkspaceWarnings().stream(),
                            c.lastWorkspaceResult().results().stream()
                                    .flatMap(r -> r.warnings().stream()
                                            .map(warning ->
                                                    r.entry().projectDir().getFileName() + ": " + warning)))
                    .toList();
        }
        return c.executionResult().stream().flatMap(r -> r.warnings().stream()).toList();
    }

    /** The warnings as rows of the panel: wrapped between words, or inside a word longer than a row. */
    private static List<String> wrap(List<String> warnings, int width) {
        List<String> lines = new ArrayList<>();
        for (String line : warnings.stream().flatMap(String::lines).toList()) {
            String rest = line;
            while (rest.length() > width) {
                int space = rest.lastIndexOf(' ', width);
                int end = space > 0 ? space : width;
                lines.add(rest.substring(0, end));
                rest = rest.substring(space > 0 ? end + 1 : end);
            }
            lines.add(rest);
        }
        return lines;
    }

    private static String warningCount(TuiController c) {
        int count = warnings(c).size();
        return count > 0 ? ", " + count + " warning(s)" : "";
    }

    private static String formatProjectRow(ProjectExecutionResult r) {
        String projectName = r.entry().projectDir().getFileName().toString();
        if (r.succeeded()) {
            int changes = r.result() != null ? r.result().changes().size() : 0;
            return String.format("%-40s  %4d change(s)  PASS", projectName, changes);
        }
        return String.format("%-40s     -           FAIL", projectName);
    }

    private static EventResult handleMouseEvent(TuiController controller, MouseEvent event) {
        if (event.kind() == MouseEventKind.SCROLL_UP) {
            controller.moveFileUp();
            return EventResult.HANDLED;
        }
        if (event.kind() == MouseEventKind.SCROLL_DOWN) {
            controller.moveFileDown();
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }

    private static EventResult handleKeyEvent(TuiController controller, dev.tamboui.tui.event.KeyEvent event) {
        boolean pageUp = event.code() == dev.tamboui.tui.event.KeyCode.PAGE_UP;
        if (pageUp || event.code() == dev.tamboui.tui.event.KeyCode.PAGE_DOWN) {
            controller.scrollWarnings(
                    pageUp ? -WARNING_PAGE : WARNING_PAGE,
                    wrap(warnings(controller), controller.warningWidth()).size() - 1);
            return EventResult.HANDLED;
        }
        boolean hasChanges =
                controller.executionResult().map(r -> !r.changes().isEmpty()).orElse(false);
        if (hasChanges) {
            if (event.isDown()) {
                controller.moveFileDown();
                return EventResult.HANDLED;
            }
            if (event.isUp()) {
                controller.moveFileUp();
                return EventResult.HANDLED;
            }
            if (event.isConfirm()) {
                controller.openFileDiff();
                return EventResult.HANDLED;
            }
        }
        if (event.isChar('q') || event.code() == dev.tamboui.tui.event.KeyCode.ESCAPE) {
            controller.goBack();
            return EventResult.HANDLED;
        }
        return EventResult.UNHANDLED;
    }
}
