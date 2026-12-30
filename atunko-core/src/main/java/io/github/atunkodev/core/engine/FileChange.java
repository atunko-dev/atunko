package io.github.atunkodev.core.engine;

import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The net effect of a run on one file. Paths are relative to the project directory.
 *
 * @param path where the file is after the run, or was before it when the run deletes the file
 * @param before content before the run, {@code null} for a new file
 * @param after content after the run, {@code null} for a deleted file
 * @param previousPath the path the file is moved away from, {@code null} when it stays where it is
 * @param recipeNames recipes that touched the file, in run order
 * @param rawContent what to write, Base64-encoded, when that is not simply {@code after} in UTF-8: a binary file, for
 *     which {@code after} is only a description, or a text file in another encoding
 */
public record FileChange(
        Path path,
        @Nullable String before,
        @Nullable String after,
        @Nullable Path previousPath,
        List<String> recipeNames,
        @Nullable String rawContent) {

    public FileChange {
        recipeNames = List.copyOf(recipeNames);
    }

    public FileChange(Path path, @Nullable String before, @Nullable String after) {
        this(path, before, after, null, List.of(), null);
    }
}
