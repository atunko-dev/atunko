package io.github.atunkodev.web;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import com.microsoft.playwright.Locator;
import io.github.atunkodev.core.recipe.RecipeInfo;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class KeyboardNavigationIntegrationTest extends PlaywrightTestBase {

    @BeforeEach
    void loadRecipes() {
        RecipeHolder.init(List.of(recipe("Alpha"), recipe("Beta"), recipe("Gamma")));
        navigateTo("/");
    }

    @Test
    void detailPanelFollowsArrowKeysWithoutCheckingRows() {
        cell("Alpha Recipe").click();
        assertThat(heading()).hasText("Alpha Recipe");

        page.keyboard().press("ArrowDown");
        assertThat(heading()).hasText("Beta Recipe");
        page.keyboard().press("ArrowDown");
        assertThat(heading()).hasText("Gamma Recipe");
        page.keyboard().press("ArrowUp");
        assertThat(heading()).hasText("Beta Recipe");

        assertThat(page.locator("vaadin-grid [aria-selected='true']")).hasCount(0);
    }

    private Locator cell(String name) {
        return page.locator("vaadin-grid-cell-content").getByText(name);
    }

    private Locator heading() {
        return page.locator("h3");
    }

    private static RecipeInfo recipe(String name) {
        return new RecipeInfo("org.test." + name, name + " Recipe", "Test recipe " + name, Set.of("java"));
    }
}
