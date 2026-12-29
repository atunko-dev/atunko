package io.github.atunkodev.core.testrecipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.cleanup.SimplifyBooleanExpressionVisitor;

/** A second recipe changing Java code, for tests that run several recipes over one file. */
public class SimplifyBooleans extends Recipe {

    @Override
    public String getDisplayName() {
        return "Simplify booleans (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Simplifies boolean expressions.";
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new SimplifyBooleanExpressionVisitor();
    }
}
