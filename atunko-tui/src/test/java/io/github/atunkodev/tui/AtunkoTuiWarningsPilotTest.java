package io.github.atunkodev.tui;

import static org.assertj.core.api.Assertions.assertThat;

import dev.tamboui.tui.event.KeyCode;
import dev.tamboui.tui.event.KeyEvent;
import dev.tamboui.tui.event.MouseEvent;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.engine.ExecutionResult;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.ProjectExecutionResult;
import io.github.atunkodev.core.engine.WorkspaceExecutionEngine;
import io.github.atunkodev.core.engine.WorkspaceExecutionResult;
import io.github.atunkodev.core.project.ProjectEntry;
import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.SessionHolder;
import io.github.atunkodev.core.project.Workspace;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AtunkoTuiWarningsPilotTest {

    private static final ExecutionResult RESULT = new ExecutionResult(
            List.of(new FileChange(Path.of("src/A.java"), "a", "b")),
            List.of(),
            List.of("org.test.Alpha: pom.xml: [repo] unreachable"));

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void recipeWarningsAreShownBelowTheChangedFiles() throws Exception {
        TuiController controller = new TuiController(PilotTestSupport.RECIPES);

        try (PilotTestSupport tui = PilotTestSupport.launch(controller)) {
            controller.showExecutionResult(RESULT);
            redraw(tui);

            assertThat(tui.screen())
                    .contains("src/A.java")
                    .contains("Warnings")
                    .contains("org.test.Alpha: pom.xml: [repo] unreachable")
                    .contains("1 file(s) changed, 1 warning(s)");
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void workspaceWarningsNameTheProject() throws Exception {
        ProjectEntry project = new ProjectEntry(Path.of("/ws/service-a"), new ProjectInfo(List.of(), List.of()));
        WorkspaceExecutionEngine engine = new WorkspaceExecutionEngine(null, null) {
            @Override
            public WorkspaceExecutionResult execute(List<RecipeEntry> recipes, Workspace workspace) {
                return new WorkspaceExecutionResult(List.of(new ProjectExecutionResult(project, RESULT, null)));
            }
        };
        TuiController controller = new TuiController(
                PilotTestSupport.RECIPES, null, null, null, null, engine, List.of(project), Path.of("/ws"));

        try (PilotTestSupport tui = PilotTestSupport.launch(controller)) {
            controller.toggleSelection();
            controller.openConfirmRun();
            controller.runSelectedRecipes(true);
            redraw(tui);

            assertThat(tui.screen()).contains("service-a: org.test.Alpha: pom.xml: [repo] unreachable");
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void aFailedRunShowsItsWarnings() throws Exception {
        TuiController controller = new TuiController(PilotTestSupport.RECIPES);

        try (PilotTestSupport tui = PilotTestSupport.launch(controller)) {
            controller.showExecutionError("Execution failed: boom", RESULT.warnings());
            redraw(tui);

            assertThat(tui.screen()).contains("boom").contains("org.test.Alpha: pom.xml: [repo] unreachable");
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void pageDownReachesTheLastWarning() throws Exception {
        TuiController controller = new TuiController(PilotTestSupport.RECIPES);
        List<String> warnings = IntStream.rangeClosed(1, 30)
                .mapToObj(i -> "warning number " + i + ".")
                .toList();

        try (PilotTestSupport tui = PilotTestSupport.launch(controller)) {
            controller.showExecutionResult(new ExecutionResult(List.of(), List.of(), warnings));
            redraw(tui);
            assertThat(tui.screen()).contains("warning number 1.").doesNotContain("warning number 30.");

            for (int i = 0; i < 5; i++) {
                tui.dispatch(KeyEvent.ofKey(KeyCode.PAGE_DOWN));
            }

            assertThat(tui.screen()).contains("warning number 30.");
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0024.9"})
    void pageDownReachesEveryWrappedRowOnANarrowTerminal() throws Exception {
        TuiController controller = new TuiController(PilotTestSupport.RECIPES);
        List<String> warnings = IntStream.rangeClosed(1, 8)
                .mapToObj(i -> "warning " + i + " " + "word ".repeat(40) + "end" + i + ".")
                .toList();

        try (PilotTestSupport tui = PilotTestSupport.launch(controller, 40)) {
            controller.showExecutionResult(new ExecutionResult(List.of(), List.of(), warnings));
            redraw(tui);
            StringBuilder seen = new StringBuilder(tui.screen());
            for (int i = 0; i < 20; i++) {
                tui.dispatch(KeyEvent.ofKey(KeyCode.PAGE_DOWN));
                seen.append(tui.screen());
            }

            for (int i = 1; i <= 8; i++) {
                assertThat(seen).contains("end" + i + ".");
            }
        }
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0010.6"})
    void workspaceResultsNameTheSkippedProjects() throws Exception {
        SessionHolder.initWorkspace(new Workspace(Path.of("/ws"), List.of(), List.of("/ws/broken: bad pom")));
        WorkspaceExecutionEngine engine = new WorkspaceExecutionEngine(null, null) {
            @Override
            public WorkspaceExecutionResult execute(List<RecipeEntry> recipes, Workspace workspace) {
                return new WorkspaceExecutionResult(List.of());
            }
        };
        TuiController controller =
                new TuiController(PilotTestSupport.RECIPES, null, null, null, null, engine, List.of(), Path.of("/ws"));

        try (PilotTestSupport tui = PilotTestSupport.launch(controller)) {
            controller.toggleSelection();
            controller.openConfirmRun();
            controller.runSelectedRecipes(true);
            redraw(tui);

            assertThat(tui.screen()).contains("Project skipped", "/ws/broken: bad pom");
        } finally {
            SessionHolder.init(List.of());
        }
    }

    @Test
    @SVCs({"atunko:SVC_TUI_0001.24"})
    void optionsOpenInTheRunDialog() throws Exception {
        TuiController controller = new TuiController(PilotTestSupport.RECIPES);

        try (PilotTestSupport tui = PilotTestSupport.launch(controller)) {
            controller.toggleSelection();
            controller.openConfirmRun();
            redraw(tui);
            tui.dispatch(KeyEvent.ofChar('o'));
            assertThat(tui.screen()).contains("Recipe Options");

            tui.dispatch(KeyEvent.ofKey(KeyCode.ESCAPE));
            assertThat(tui.screen()).contains("Execution Order").doesNotContain("Recipe Options");
        }
    }

    private static void redraw(PilotTestSupport tui) {
        tui.dispatch(MouseEvent.scrollUp(5, 10));
    }
}
