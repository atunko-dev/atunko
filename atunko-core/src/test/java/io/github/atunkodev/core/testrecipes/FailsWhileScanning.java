package io.github.atunkodev.core.testrecipes;

import org.openrewrite.ExecutionContext;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;

/** Throws while it looks through the files, before it changes any. */
public class FailsWhileScanning extends ScanningRecipe<Object> {

    @Override
    public String getDisplayName() {
        return "Fails while scanning (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Throws in the scanning phase.";
    }

    @Override
    public Object getInitialValue(ExecutionContext ctx) {
        return new Object();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Object acc) {
        return new TreeVisitor<>() {
            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile) {
                    throw new IllegalStateException("cannot scan");
                }
                return tree;
            }
        };
    }
}
