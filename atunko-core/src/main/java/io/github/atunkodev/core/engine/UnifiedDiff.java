package io.github.atunkodev.core.engine;

import com.github.difflib.DiffUtils;
import com.github.difflib.UnifiedDiffUtils;
import com.github.difflib.patch.Patch;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Renders a {@link FileChange} as a unified diff. */
public final class UnifiedDiff {

    private static final int CONTEXT_LINES = 3;

    private UnifiedDiff() {}

    /** The diff of one file, or an empty string when its content and path are unchanged. */
    public static String of(FileChange change) {
        List<String> before = splitLines(change.before());
        List<String> after = splitLines(change.after());

        String fromName = change.before() == null
                ? "/dev/null"
                : "a/" + (change.previousPath() != null ? change.previousPath() : change.path());
        String toName = change.after() == null ? "/dev/null" : "b/" + change.path();

        Patch<String> patch = DiffUtils.diff(before, after);
        if (patch.getDeltas().isEmpty() && change.previousPath() != null) {
            return "rename from " + change.previousPath() + "\nrename to " + change.path();
        }
        List<String> lines = UnifiedDiffUtils.generateUnifiedDiff(fromName, toName, before, patch, CONTEXT_LINES);
        return String.join("\n", lines);
    }

    private static List<String> splitLines(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        return Arrays.asList(text.replace("\r\n", "\n").split("\n", -1));
    }
}
