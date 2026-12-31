package io.github.atunkodev.core.testrecipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.marker.Markup;

public class WarnsThenFails extends Recipe {

    @Override
    public String getDisplayName() {
        return "WarnsThenFails (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Warns on classes and throws on classes called Bad.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration declaration, ExecutionContext ctx) {
                if (declaration.getSimpleName().equals("Bad")) {
                    throw new IllegalStateException("cannot handle Bad");
                }
                return Markup.warn(declaration, new IllegalStateException("repository unreachable"));
            }
        };
    }
}
