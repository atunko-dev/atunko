package io.github.atunkodev.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.AppServices;
import io.github.atunkodev.core.engine.ChangeApplier;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.atunkodev.core.project.ProjectSourceParser;
import io.github.atunkodev.core.recipe.RecipeDiscoveryService;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class WebUiCommandTest {

    private static RecipeDiscoveryService emptyDiscovery() {
        return new RecipeDiscoveryService() {
            @Override
            public java.util.List<io.github.atunkodev.core.recipe.RecipeInfo> discoverAll() {
                return List.of();
            }
        };
    }

    private static WebUiCommand newCommand() {
        return new WebUiCommand(emptyDiscovery(), null, null, null);
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001"})
    void commandCanBeInstantiated() {
        assertThat(newCommand()).isNotNull();
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.3"})
    void commandDefaultPortIs8080() {
        assertThat(newCommand().getPort()).isEqualTo(8080);
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.3"})
    void commandCustomPortIsApplied() {
        WebUiCommand command = newCommand();
        new CommandLine(command).parseArgs("--port", "9090");
        assertThat(command.getPort()).isEqualTo(9090);
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.10"})
    void commandDefaultProjectDirIsCurrent() {
        assertThat(newCommand().getProjectDir()).isEqualTo(Path.of("."));
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.11"})
    void commandCustomProjectDirIsApplied() {
        WebUiCommand command = newCommand();
        new CommandLine(command).parseArgs("--project-dir", "/some/project");
        assertThat(command.getProjectDir()).isEqualTo(Path.of("/some/project"));
    }

    @AfterEach
    void resetAppServices() {
        AppServices.init(null, null, null);
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.12"})
    void appServicesInitialisedWithInjectedInstances() {
        RecipeExecutionEngine engine = new RecipeExecutionEngine(null);
        ProjectSourceParser parser = new ProjectSourceParser();
        ChangeApplier applier = new ChangeApplier();

        AppServices.init(engine, parser, applier);

        assertThat(AppServices.getEngine()).isSameAs(engine);
        assertThat(AppServices.getSourceParser()).isSameAs(parser);
        assertThat(AppServices.getChangeApplier()).isSameAs(applier);
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0006"})
    void listensOnLocalhostUnlessToldOtherwise() {
        WebUiCommand command = newCommand();
        assertThat(command.getHost()).isEqualTo("localhost");
        new CommandLine(command).parseArgs("--host", "0.0.0.0");
        assertThat(command.getHost()).isEqualTo("0.0.0.0");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0020.5"})
    void offersTheRecipeFilesOfTheConfigDir(@TempDir Path configDir) throws Exception {
        Path file = configDir.resolve("recipes/mine.yml");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
            type: specs.openrewrite.org/v1beta/recipe
            name: com.example.Mine
            displayName: Mine
            description: Mine.
            recipeList:
              - org.openrewrite.java.RemoveUnusedImports
            """);
        String previous = System.getProperty("atunko.config.dir");
        System.setProperty("atunko.config.dir", configDir.toString());
        try {
            assertThat(newCommand().toolchain().discoveryService().discoverAll())
                    .anyMatch(recipe -> recipe.name().equals("com.example.Mine"));
        } finally {
            if (previous == null) {
                System.clearProperty("atunko.config.dir");
            } else {
                System.setProperty("atunko.config.dir", previous);
            }
        }
    }
}
