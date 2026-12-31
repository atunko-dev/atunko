package io.github.atunkodev.web.view;

import static com.github.mvysny.kaributesting.v10.LocatorJ._find;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.mvysny.kaributesting.v10.MockVaadin;
import com.github.mvysny.kaributesting.v10.Routes;
import com.vaadin.flow.component.html.Span;
import io.github.atunkodev.core.AppServices;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.config.RunConfig;
import io.github.atunkodev.core.project.ProjectEntry;
import io.github.atunkodev.core.project.SessionHolder;
import io.github.atunkodev.core.recipe.RecipeInfo;
import io.github.atunkodev.web.RecipeHolder;
import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FilteredSelectionTest {

    private static final Routes ROUTES = new Routes().autoDiscoverViews("io.github.atunkodev.web");

    private static final RecipeInfo CHILD = recipe("org.test.Child", "Child", List.of());
    private static final RecipeInfo SIBLING = recipe("org.test.Sibling", "Sibling", List.of());
    private static final RecipeInfo COMPOSITE = recipe("org.test.Composite", "Composite", List.of(CHILD, SIBLING));
    private static final RecipeInfo OTHER = recipe("org.test.Other", "Other", List.of());

    private RecipeBrowserView view;

    private static RecipeInfo recipe(String name, String displayName, List<RecipeInfo> parts) {
        return new RecipeInfo(name, displayName, displayName + " recipe", Set.of(), parts);
    }

    @BeforeEach
    void setUp() {
        AppServices.init(null, null, null);
        SessionHolder.init(List.of(new ProjectEntry(Path.of("."), null)));
        RecipeHolder.init(List.of(COMPOSITE, CHILD, SIBLING, OTHER));
        MockVaadin.setup(ROUTES);
        view = _get(RecipeBrowserView.class);
    }

    @AfterEach
    void tearDown() {
        MockVaadin.tearDown();
    }

    private List<String> spanTexts() {
        return _find(Span.class).stream().map(Span::getText).toList();
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.38"})
    void selectionSurvivesASearchThatHidesIt() {
        view.getCascadeHandler().selectItem(OTHER);

        view.applyTextFilter("Sibling");

        assertThat(view.getSelectedRecipes()).containsExactly(OTHER);
        assertThat(view.orderedSelection()).containsExactly(OTHER);
        assertThat(spanTexts()).contains("1 selected (1 not shown)");

        view.applyTextFilter("");

        assertThat(view.getSelectedRecipes()).containsExactly(OTHER);
        assertThat(view.getTreeGrid().getSelectedItems())
                .extracting(TreeNode::recipe)
                .containsExactly(OTHER);
        assertThat(spanTexts()).contains("1 selected");
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.38"})
    void deselectAllAlsoUnselectsHiddenRecipes() {
        view.getCascadeHandler().selectItem(OTHER);
        view.applyTextFilter("Sibling");

        view.deselectAll();
        view.applyTextFilter("");

        assertThat(view.getSelectedRecipes()).isEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.38"})
    void aLoadedConfigurationSelectsRecipesThatTheFilterHides() {
        view.applyTextFilter("Sibling");

        view.applyRunConfig(new RunConfig(List.of(new RecipeEntry(OTHER.name()))));

        assertThat(view.getSelectedRecipes()).containsExactly(OTHER);
    }

    @Test
    @SVCs({"atunko:SVC_WEB_0001.39"})
    void uncheckingAPartDropsTheHiddenComposite() {
        view.getCascadeHandler().selectItem(COMPOSITE);
        view.applyTextFilter("Child recipe");
        TreeNode child = new TreeNode(CHILD, CHILD.name());
        assertThat(view.getSelectedRecipes()).contains(COMPOSITE);

        view.getTreeGrid().asMultiSelect().deselect(child);

        assertThat(view.getSelectedRecipes()).containsExactly(SIBLING);
    }
}
