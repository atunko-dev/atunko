package io.github.atunkodev.cli.testrecipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.marker.Markup;

/** Attaches a warning to every file, as dependency recipes do when a repository cannot be reached. */
public class WarnsInFiles extends Recipe {

    @Override
    public String getDisplayName() {
        return "Warns in files (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Attaches a warning to every file.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new TreeVisitor<>() {
            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                return tree instanceof SourceFile
                                && tree.getMarkers()
                                        .findFirst(Markup.Warn.class)
                                        .isEmpty()
                        ? Markup.warn(tree, new IllegalStateException("repository unreachable"))
                        : tree;
            }
        };
    }
}
