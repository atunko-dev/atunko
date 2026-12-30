package io.github.atunkodev.tui;

import static org.assertj.core.api.Assertions.assertThat;

import dev.tamboui.tui.event.MouseEvent;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.engine.ExecutionResult;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.ProjectExecutionResult;
import io.github.atunkodev.core.engine.WorkspaceExecutionEngine;
import io.github.atunkodev.core.engine.WorkspaceExecutionResult;
import io.github.atunkodev.core.project.ProjectEntry;
import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.Workspace;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import java.util.List;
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

    private static void redraw(PilotTestSupport tui) {
        tui.dispatch(MouseEvent.scrollUp(5, 10));
    }
}
