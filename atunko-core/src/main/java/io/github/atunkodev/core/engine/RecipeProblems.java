package io.github.atunkodev.core.engine;

import io.github.reqstool.annotations.Requirements;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.openrewrite.RecipeRun;
import org.openrewrite.Result;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.marker.Markup;
import org.openrewrite.table.SourcesFileErrors;

/**
 * Finds the errors and warnings of a recipe run. OpenRewrite does not throw when a recipe fails on a file: it attaches
 * the error to the file and carries on, so without this check the run looks successful.
 */
final class RecipeProblems {

    private RecipeProblems() {}

    /** Describes the first file the recipe failed on and counts the others; empty when there was no error. */
    @Requirements({"atunko:CORE_0024.8"})
    static Optional<String> describeErrors(RecipeRun run) {
        Map<String, String> reasonByFile = new LinkedHashMap<>();
        // The table has every exception, also those of the scanning phase, which leave no trace in the results.
        for (SourcesFileErrors.Row row : run.getDataTableRows(SourcesFileErrors.class)) {
            reasonByFile.putIfAbsent(unixPath(row.getSourcePath()), firstLine(row.getStackTrace()));
        }
        // Recipes can also attach an error themselves instead of throwing.
        for (Result result : run.getChangeset().getAllResults()) {
            added(result, Markup.Error.class).stream()
                    .findFirst()
                    .ifPresent(error -> reasonByFile.putIfAbsent(pathAfter(result), reason(error)));
        }
        return reasonByFile.entrySet().stream().findFirst().map(first -> {
            String others = others(reasonByFile.size());
            return "failed on " + first.getKey() + ": " + first.getValue()
                    + (others.isEmpty() ? "" : " (" + others + ")");
        });
    }

    /**
     * The warnings a recipe attached to files, for example because a dependency could not be downloaded. The same
     * warning on several files is one entry.
     */
    @Requirements({"atunko:CORE_0024.9"})
    static List<String> describeWarnings(String recipeName, List<Result> results) {
        Map<String, Set<String>> filesByReason = new LinkedHashMap<>();
        for (Result result : results) {
            for (Markup.Warn warning : added(result, Markup.Warn.class)) {
                filesByReason
                        .computeIfAbsent(reason(warning), r -> new LinkedHashSet<>())
                        .add(pathAfter(result));
            }
        }
        return filesByReason.entrySet().stream()
                .map(entry -> {
                    String others = others(entry.getValue().size());
                    return recipeName + ": " + entry.getValue().iterator().next()
                            + (others.isEmpty() ? "" : " " + others) + ": " + entry.getKey();
                })
                .toList();
    }

    private static String others(int fileCount) {
        return switch (fileCount) {
            case 1 -> "";
            case 2 -> "and 1 more file";
            default -> "and " + (fileCount - 1) + " more files";
        };
    }

    private static String pathAfter(Result result) {
        return unixPath(result.getAfter().getSourcePath().toString());
    }

    private static String reason(Markup markup) {
        String message = markup.getMessage();
        return firstLine(message != null && !message.isBlank() ? message.strip() : markup.getDetail());
    }

    private static String firstLine(@Nullable String text) {
        return text == null ? "unknown reason" : text.lines().findFirst().orElse("unknown reason");
    }

    private static String unixPath(String path) {
        return path.replace('\\', '/');
    }

    /** The markers of a type that the recipe added; those that were there before are not its doing. */
    private static <M extends Markup> List<M> added(Result result, Class<M> type) {
        List<M> markers = markersIn(result.getAfter(), type);
        // By id: two markers that say the same are equal, so removeAll would also drop a new one on another element.
        Set<UUID> existing =
                markersIn(result.getBefore(), type).stream().map(Markup::getId).collect(Collectors.toSet());
        markers.removeIf(marker -> existing.contains(marker.getId()));
        return markers;
    }

    private static <M extends Markup> List<M> markersIn(@Nullable SourceFile file, Class<M> type) {
        List<M> markers = new ArrayList<>();
        if (file != null) {
            new TreeVisitor<Tree, List<M>>() {
                @Override
                public Tree preVisit(Tree tree, List<M> found) {
                    found.addAll(tree.getMarkers().findAll(type));
                    return tree;
                }
            }.visit(file, markers);
        }
        return markers;
    }
}
