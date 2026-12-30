package io.github.atunkodev.core.testrecipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.marker.Markup;

/** Attaches a warning to every class, as dependency recipes do when a repository cannot be reached. */
public class WarnsInFiles extends Recipe {

    @Override
    public String getDisplayName() {
        return "Warns in files (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Attaches a warning to every class.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration declaration, ExecutionContext ctx) {
                return declaration.getMarkers().findFirst(Markup.Warn.class).isPresent()
                        ? declaration
                        : Markup.warn(declaration, new IllegalStateException("repository unreachable"));
            }
        };
    }
}
