package io.github.atunkodev.core.testrecipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;

/** Renames every class, but throws on classes called {@code Bad}. */
public class FailsOnSomeFiles extends Recipe {

    @Override
    public String getDisplayName() {
        return "Fails on some files (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Throws while changing classes called Bad.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration declaration, ExecutionContext ctx) {
                if (declaration.getSimpleName().equals("Bad")) {
                    throw new IllegalStateException("cannot handle Bad");
                }
                return declaration.withName(declaration.getName().withSimpleName("Renamed"));
            }
        };
    }
}
