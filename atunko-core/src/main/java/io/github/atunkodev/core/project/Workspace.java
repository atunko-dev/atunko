package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.nio.file.Path;
import java.util.List;

/**
 * A set of discovered projects rooted at a common directory.
 *
 * @param skipped directories with a build that could not be read, each with the reason
 */
@Requirements({"atunko:CORE_0010"})
public record Workspace(Path root, List<ProjectEntry> projects, List<String> skipped) {

    public Workspace {
        projects = List.copyOf(projects);
        skipped = List.copyOf(skipped);
    }

    public Workspace(Path root, List<ProjectEntry> projects) {
        this(root, projects, List.of());
    }
}
