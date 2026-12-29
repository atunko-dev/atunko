package io.github.atunkodev.core.engine;

import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

public class ChangeApplier {

    /**
     * Writes the changes below the project directory. Everything that goes away is removed before anything is written,
     * so files that swap names do not delete each other.
     */
    @Requirements({"atunko:CORE_0024.1", "atunko:CORE_0024.3", "atunko:CORE_0024.7"})
    public void apply(Path projectDir, List<FileChange> changes) {
        Path absoluteDir = projectDir.toAbsolutePath().normalize();
        try {
            for (FileChange change : changes) {
                if (change.after() == null) {
                    Files.deleteIfExists(absoluteDir.resolve(change.path()));
                } else if (change.previousPath() != null) {
                    Files.deleteIfExists(absoluteDir.resolve(change.previousPath()));
                }
            }
            for (FileChange change : changes) {
                if (change.after() != null) {
                    Path target = absoluteDir.resolve(change.path());
                    Files.createDirectories(target.getParent());
                    if (change.rawContent() != null) {
                        Files.write(target, Base64.getDecoder().decode(change.rawContent()));
                    } else {
                        Files.writeString(target, change.after());
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
