package io.github.atunkodev.cli;

import io.github.atunkodev.core.RecipeToolchain;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.config.RunConfig;
import io.github.atunkodev.core.config.RunConfigService;
import io.github.atunkodev.core.engine.ChangeApplier;
import io.github.atunkodev.core.engine.ExecutionResult;
import io.github.atunkodev.core.engine.FileChange;
import io.github.atunkodev.core.engine.ProjectExecutionResult;
import io.github.atunkodev.core.engine.RecipeExecutionEngine;
import io.github.atunkodev.core.engine.RecipeExecutionException;
import io.github.atunkodev.core.engine.UnifiedDiff;
import io.github.atunkodev.core.engine.WorkspaceExecutionEngine;
import io.github.atunkodev.core.engine.WorkspaceExecutionResult;
import io.github.atunkodev.core.git.GitCheckpointService;
import io.github.atunkodev.core.project.ParsedSourcesCache;
import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.ProjectLoader;
import io.github.atunkodev.core.project.ProjectSourceParser;
import io.github.atunkodev.core.project.ScanCache;
import io.github.atunkodev.core.project.Workspace;
import io.github.atunkodev.core.project.WorkspaceScanner;
import io.github.atunkodev.daemon.AtunkoVersion;
import io.github.atunkodev.daemon.DaemonClient;
import io.github.atunkodev.daemon.protocol.DaemonMessage;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openrewrite.SourceFile;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

@Command(
        name = "run",
        description = "Execute an OpenRewrite recipe against a project or workspace",
        mixinStandardHelpOptions = true)
public class RunCommand implements Runnable {

    @Option(
            names = {"-r", "--recipe"},
            description = "Fully qualified recipe name (either this or --config)")
    private String recipe;

    @Option(
            names = {"-c", "--config"},
            description = "Run configuration file whose recipes are run in order, with their options")
    private Path configFile;

    @Option(
            names = "--option",
            paramLabel = "<name=value>",
            description = "Option of the recipe given with --recipe (repeatable); separate list values with commas")
    private Map<String, String> options = new LinkedHashMap<>();

    @Option(names = "--dry-run", description = "Print the changes as a unified diff without writing anything")
    private boolean dryRun;

    @Option(names = "--project-dir", description = "Path to a single project directory")
    private Path projectDir;

    @Option(names = "--workspace", description = "Path to a workspace root — scans for all projects underneath")
    private Path workspaceDir;

    @Option(
            names = "--recipe-jar",
            description = "User recipe jar added to the execution environment (repeatable), "
                    + "so recipes discovered via `list --recipe-jar` can also be run")
    private List<Path> recipeJars = List.of();

    @Option(
            names = "--recipes-file",
            description = "User recipe YAML file added to the execution environment (repeatable), "
                    + "so recipes discovered via `list --recipes-file` can also be run")
    private List<Path> recipeFiles = List.of();

    @Option(
            names = "--no-daemon",
            description = "Execute in this process instead of through a daemon, starting and contacting none")
    private boolean noDaemon;

    @Option(
            names = "--git-checkpoint",
            description = "Create a git stash checkpoint per project before applying changes"
                    + " (restore with the printed `git restore --source=<sha> -- .` command)")
    private boolean gitCheckpoint;

    @Spec
    private CommandSpec spec;

    private final RecipeExecutionEngine engine;
    private final ProjectSourceParser sourceParser;
    private final ChangeApplier changeApplier;
    private final GitCheckpointService checkpointService;
    private final DaemonClient daemonClient;

    public RunCommand() {
        this(new RecipeExecutionEngine(), new ProjectSourceParser(), new ChangeApplier());
    }

    public RunCommand(RecipeExecutionEngine engine, ProjectSourceParser sourceParser, ChangeApplier changeApplier) {
        this(engine, sourceParser, changeApplier, new GitCheckpointService());
    }

    public RunCommand(
            RecipeExecutionEngine engine,
            ProjectSourceParser sourceParser,
            ChangeApplier changeApplier,
            GitCheckpointService checkpointService) {
        this(engine, sourceParser, changeApplier, checkpointService, new DaemonClient(AtunkoVersion.current()));
    }

    public RunCommand(
            RecipeExecutionEngine engine,
            ProjectSourceParser sourceParser,
            ChangeApplier changeApplier,
            GitCheckpointService checkpointService,
            DaemonClient daemonClient) {
        this.engine = engine;
        this.sourceParser = sourceParser;
        this.changeApplier = changeApplier;
        this.checkpointService = checkpointService;
        this.daemonClient = daemonClient;
    }

    /** What this invocation runs, from {@code --recipe} or {@code --config}. */
    private List<RecipeEntry> entries;

    @Override
    @Requirements({"atunko:CLI_0003", "atunko:CLI_0005", "atunko:CLI_0005.1", "atunko:CLI_0005.2"})
    public void run() {
        entries = recipeEntries();
        if (workspaceDir != null) {
            runWorkspace();
        } else if (projectDir != null) {
            runSingleProject();
        } else {
            spec.commandLine().getErr().println("Error: one of --project-dir or --workspace is required");
            spec.commandLine().usage(spec.commandLine().getErr());
            throw new picocli.CommandLine.ParameterException(
                    spec.commandLine(), "one of --project-dir or --workspace is required");
        }
    }

    @Requirements({"atunko:CLI_0010", "atunko:CLI_0012"})
    private List<RecipeEntry> recipeEntries() {
        if ((recipe == null) == (configFile == null)) {
            throw usageError("exactly one of --recipe or --config is required");
        }
        if (recipe != null) {
            return List.of(new RecipeEntry(recipe, options.isEmpty() ? null : new LinkedHashMap<>(options), null));
        }
        if (!options.isEmpty()) {
            throw usageError("--option needs --recipe; set the options of a run configuration in its file");
        }
        RunConfig config;
        try {
            config = new RunConfigService().load(configFile);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read run configuration " + configFile + ": " + e.getMessage(), e);
        }
        if (config.recipes() == null || config.recipes().isEmpty()) {
            throw usageError("no recipes in " + configFile);
        }
        for (RecipeEntry entry : config.recipes()) {
            if (entry.exclude() != null && !entry.exclude().isEmpty()) {
                // Running it anyway would apply exactly what the file says not to.
                throw usageError(
                        "run cannot exclude sub-recipes yet: " + entry.name() + " excludes " + entry.exclude());
            }
        }
        return config.recipes();
    }

    private picocli.CommandLine.ParameterException usageError(String message) {
        return new picocli.CommandLine.ParameterException(spec.commandLine(), message);
    }

    private String runName() {
        return recipe != null ? "recipe: " + recipe : "run configuration: " + configFile;
    }

    /**
     * Creates an optional git stash checkpoint immediately before changes are applied to {@code dir}, so the
     * snapshot reflects the files the recipe output is about to overwrite.
     *
     * <p>Degrades gracefully: a missing git binary, a directory outside any git repository, unmodified tracked
     * files, or a git failure each print a clear message and the run continues without a checkpoint — but a
     * failure is reported as a failure, never as a clean tree.
     */
    @Requirements({"atunko:CORE_0006.3"})
    private void maybeCreateGitCheckpoint(Path dir) {
        if (!gitCheckpoint) {
            return;
        }
        // Progress, not the result of the run: stdout stays clean for the changes.
        PrintWriter out = spec.commandLine().getErr();
        GitCheckpointService.Outcome outcome = checkpointService.checkpoint(dir);
        switch (outcome.status()) {
            case NO_GIT -> out.println("git executable not found - continuing without checkpoint");
            case NOT_A_REPOSITORY -> out.println("Not a git repository: " + dir + " - continuing without checkpoint");
            case NOTHING_TO_STASH ->
                out.println(
                        outcome.untrackedPresent()
                                ? "No tracked changes to checkpoint - untracked files are NOT covered by the"
                                        + " checkpoint"
                                : "Working tree clean - no git checkpoint needed");
            case FAILED ->
                out.println("Git checkpoint FAILED (" + outcome.detail() + ") - continuing without checkpoint");
            case CREATED -> {
                out.println("Git checkpoint created: " + outcome.checkpoint().stashSha());
                out.println("Restore with: " + outcome.checkpoint().restoreCommand());
                if (outcome.untrackedPresent()) {
                    out.println("Note: untracked files are NOT covered by the checkpoint");
                }
            }
            default -> throw new IllegalStateException("Unexpected checkpoint status: " + outcome.status());
        }
    }

    /** The injected engine, or a user-source-aware one when user recipe jars or files are in play. */
    @Requirements({"atunko:CLI_0008.1"})
    private RecipeExecutionEngine effectiveEngine() {
        return RecipeToolchain.resolve(null, engine, recipeJars, recipeFiles).engine();
    }

    @Requirements({"atunko:CLI_0003.1"})
    private void runSingleProject() {
        PrintWriter out = spec.commandLine().getOut();

        List<FileChange> changes = daemonChanges();
        if (changes == null) {
            ProjectInfo project = ProjectLoader.load(projectDir);
            if (project.warning() != null) {
                warn(project.warning());
            }
            project.sourceWarnings(projectDir).forEach(this::warn);
            List<SourceFile> sources = sourceParser.parse(projectDir, project);
            // Also without sources: a recipe or option that does not exist is an error wherever it is run.
            ExecutionResult result = effectiveEngine().execute(entries, sources).orThrow();
            if (sources.isEmpty()) {
                out.println("No source files found in " + projectDir);
                out.flush();
                return;
            }
            result.warnings().forEach(this::warn);
            changes = result.changes();
        }

        reportAndApply(out, changes);
    }

    private void warn(String warning) {
        spec.commandLine().getErr().println("Warning: " + warning);
    }

    private void reportAndApply(PrintWriter out, List<FileChange> changes) {
        if (changes.isEmpty()) {
            out.println("No changes produced by " + runName());
        } else if (dryRun) {
            printDiffs(out, changes);
            out.println("\n" + changes.size() + " file(s) would change. Nothing was written.");
        } else {
            maybeCreateGitCheckpoint(projectDir);
            changeApplier.apply(projectDir, changes);
            for (FileChange change : changes) {
                out.println(
                        change.previousPath() == null
                                ? "Changed: " + change.path()
                                : "Moved: " + change.previousPath() + " -> " + change.path());
            }
            out.println("\n" + changes.size() + " file(s) changed.");
        }
        out.flush();
    }

    @Requirements({"atunko:CLI_0011"})
    private void printDiffs(PrintWriter out, List<FileChange> changes) {
        changes.forEach(change -> out.println(UnifiedDiff.of(change)));
    }

    /**
     * The daemon's answer, or {@code null} when this run must execute in-process.
     *
     * <p>A daemon problem is never fatal: the reason goes to stderr as a warning and the caller re-runs the recipe
     * here, producing the same result the user would have got without a daemon at all.
     */
    @Requirements({"atunko:CLI_0009", "atunko:CLI_0009.1", "atunko:CLI_0009.2"})
    private List<FileChange> daemonChanges() {
        if (!daemonEligible()) {
            return null;
        }
        DaemonClient.Attempt attempt = daemonClient.execute(projectDir, new DaemonMessage.Execute(entries, dryRun));

        if (attempt.recipeFailure() != null) {
            throw new RecipeExecutionException(attempt.recipeFailure(), attempt.recipeWarnings());
        }
        if (attempt.result().isEmpty()) {
            spec.commandLine()
                    .getErr()
                    .println("Daemon unavailable (" + attempt.fallbackReason() + ") - running in this process");
            return null;
        }
        if (attempt.startedDaemon()) {
            spec.commandLine()
                    .getErr()
                    .println("Started an atunko daemon for " + projectDir
                            + " (stop it with `atunko daemon stop`, or use --no-daemon)");
        }
        attempt.result().get().warnings().forEach(this::warn);
        return attempt.result().get().changedFiles().stream()
                .map(DaemonMessage.ChangedFile::toFileChange)
                .toList();
    }

    /**
     * User recipe jars and files are deliberately excluded: the daemon builds its environment from its own
     * classpath, so a run carrying extra recipe sources would silently not see them.
     */
    @Requirements({"atunko:CLI_0009.2"})
    private boolean daemonEligible() {
        // A running daemon keeps its own cache setting, so a run that turns caching off stays in this process.
        return !noDaemon
                && !DaemonClient.disabledByConfiguration()
                && !Boolean.getBoolean(ParsedSourcesCache.DISABLE_PROPERTY)
                && !Boolean.getBoolean(ScanCache.DISABLE_PROPERTY)
                && recipeJars.isEmpty()
                && recipeFiles.isEmpty();
    }

    @Requirements({"atunko:CLI_0005", "atunko:CLI_0005.1", "atunko:CLI_0005.2"})
    private void runWorkspace() {
        PrintWriter out = spec.commandLine().getOut();
        Workspace workspace = WorkspaceScanner.scan(workspaceDir);
        workspace.skippedWarnings().forEach(this::warn);

        if (workspace.projects().isEmpty()) {
            out.println("No projects found in workspace: " + workspaceDir);
            out.flush();
            return;
        }

        // One-shot run: every project is visited exactly once, so a live cache could never hit and would
        // only pin every project's LSTs in memory until the process exits.
        WorkspaceExecutionEngine workspaceEngine = new WorkspaceExecutionEngine(
                effectiveEngine(), new ParsedSourcesCache(new ProjectSourceParser(), false));
        WorkspaceExecutionResult result = workspaceEngine.execute(entries, workspace);

        applyWorkspaceChanges(result);
        printSummaryTable(out, result);
        out.flush();

        if (result.hasFailures()) {
            throw new picocli.CommandLine.ExecutionException(
                    spec.commandLine(), result.failureCount() + " project(s) failed");
        }
    }

    /**
     * Applies each successful project's changes, checkpointing per project directory: workspace projects are
     * frequently independent git repositories, so one checkpoint at the workspace root could cover none of them.
     */
    private void applyWorkspaceChanges(WorkspaceExecutionResult result) {
        for (ProjectExecutionResult pr : result.results()) {
            pr.warnings().forEach(warning -> warn(pr.entry().projectDir().getFileName() + ": " + warning));
            if (pr.succeeded() && !pr.result().changes().isEmpty()) {
                if (dryRun) {
                    PrintWriter out = spec.commandLine().getOut();
                    out.println("# " + pr.entry().projectDir());
                    printDiffs(out, pr.result().changes());
                    continue;
                }
                maybeCreateGitCheckpoint(pr.entry().projectDir());
                changeApplier.apply(pr.entry().projectDir(), pr.result().changes());
            }
        }
    }

    private void printSummaryTable(PrintWriter out, WorkspaceExecutionResult result) {
        out.println();
        out.printf("%-50s %8s  %s%n", "Project", "Changes", "Status");
        out.println("-".repeat(70));
        for (ProjectExecutionResult pr : result.results()) {
            String name = pr.entry().projectDir().getFileName().toString();
            if (pr.succeeded()) {
                int changes = pr.result().changes().size();
                out.printf("%-50s %8d  PASS%n", name, changes);
            } else {
                out.printf(
                        "%-50s %8s  FAIL (%s)%n",
                        name,
                        "-",
                        pr.failure().getMessage() != null
                                ? pr.failure().getMessage()
                                : pr.failure().getClass().getSimpleName());
            }
        }
        out.println("-".repeat(70));
        out.printf(
                "Total: %d project(s), %d change(s), %d failure(s)%n",
                result.results().size(), result.totalChanges(), result.failureCount());
        if (dryRun) {
            out.println("Dry run: nothing was written.");
        }
    }
}
