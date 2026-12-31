package io.github.atunkodev.web.view;

import static com.github.mvysny.kaributesting.v10.LocatorJ._find;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.mvysny.kaributesting.v10.MockVaadin;
import com.github.mvysny.kaributesting.v10.Routes;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.page.ColorScheme;
import com.vaadin.flow.theme.aura.Aura;
import io.github.atunkodev.core.AppServices;
import io.github.atunkodev.core.project.ProjectEntry;
import io.github.atunkodev.core.project.SessionHolder;
import io.github.atunkodev.web.AppShell;
import io.github.atunkodev.web.RecipeHolder;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class VisualDesignTest {

    private static final Routes ROUTES = new Routes().autoDiscoverViews("io.github.atunkodev.web");

    @AfterEach
    void tearDown() {
        MockVaadin.tearDown();
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0005"})
    void appShellLoadsAuraAndTheAtunkoStylesInBothColourSchemes() {
        assertThat(Arrays.stream(AppShell.class.getAnnotationsByType(StyleSheet.class))
                        .map(StyleSheet::value))
                .containsExactly(Aura.STYLESHEET, "atunko.css");
        assertThat(AppShell.class.getAnnotation(ColorScheme.class).value()).isEqualTo(ColorScheme.Value.LIGHT_DARK);
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0005.1"})
    void dryRunIsTheOnlyPrimaryButtonOfTheMainView() {
        AppServices.init(null, null, null);
        SessionHolder.init(List.of(new ProjectEntry(Path.of("."), null)));
        RecipeHolder.init(List.of());
        MockVaadin.setup(ROUTES);

        assertThat(_find(Button.class).stream()
                        .filter(button -> button.getThemeNames().contains("primary"))
                        .map(Button::getText))
                .containsExactly("Dry Run");
    }
}
