package io.github.atunkodev.core.testrecipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.marker.Markup;

public class WarnsOnClasses extends Recipe {

    @Override
    public String getDisplayName() {
        return "WarnsOnClasses (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Warns on every class.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration declaration, ExecutionContext ctx) {
                return Markup.warn(declaration, new IllegalStateException("repository unreachable"));
            }
        };
    }
}
