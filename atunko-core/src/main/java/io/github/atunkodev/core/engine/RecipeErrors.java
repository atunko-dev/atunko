package io.github.atunkodev.core.engine;

import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.openrewrite.RecipeRun;
import org.openrewrite.Result;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.marker.Markup;
import org.openrewrite.table.SourcesFileErrors;

/**
 * Finds the errors of a recipe run. OpenRewrite does not throw when a recipe fails on a file: it attaches the error
 * to the file and carries on, so without this check the run looks successful.
 */
@Requirements({"atunko:CORE_0024.8"})
final class RecipeErrors {

    private RecipeErrors() {}

    /** Describes the first file the recipe failed on and counts the others; empty when there was no error. */
    static Optional<String> describe(RecipeRun run) {
        Map<String, String> reasonByFile = new LinkedHashMap<>();
        // The table has every exception, also those of the scanning phase, which leave no trace in the results.
        for (SourcesFileErrors.Row row : run.getDataTableRows(SourcesFileErrors.class)) {
            reasonByFile.putIfAbsent(unixPath(row.getSourcePath()), firstLine(row.getStackTrace()));
        }
        // Recipes can also attach an error themselves instead of throwing.
        for (Result result : run.getChangeset().getAllResults()) {
            if (result.getAfter() != null) {
                List<Markup.Error> errors = errorsIn(result.getAfter());
                errors.removeAll(errorsIn(result.getBefore()));
                errors.stream()
                        .findFirst()
                        .ifPresent(error -> reasonByFile.putIfAbsent(
                                unixPath(result.getAfter().getSourcePath().toString()), reason(error)));
            }
        }
        return reasonByFile.entrySet().stream().findFirst().map(first -> {
            int others = reasonByFile.size() - 1;
            String suffix = others == 0 ? "" : " (and " + others + (others == 1 ? " more file)" : " more files)");
            return "failed on " + first.getKey() + ": " + first.getValue() + suffix;
        });
    }

    private static String reason(Markup.Error error) {
        return error.getMessage() != null ? error.getMessage() : firstLine(error.getDetail());
    }

    private static String firstLine(String text) {
        return text.lines().findFirst().orElse("unknown error");
    }

    private static String unixPath(String path) {
        return path.replace('\\', '/');
    }

    private static List<Markup.Error> errorsIn(@Nullable SourceFile file) {
        List<Markup.Error> errors = new ArrayList<>();
        if (file != null) {
            new TreeVisitor<Tree, List<Markup.Error>>() {
                @Override
                public Tree preVisit(Tree tree, List<Markup.Error> found) {
                    found.addAll(tree.getMarkers().findAll(Markup.Error.class));
                    return tree;
                }
            }.visit(file, errors);
        }
        return errors;
    }
}
