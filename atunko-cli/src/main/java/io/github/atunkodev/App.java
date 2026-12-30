package io.github.atunkodev;

import io.github.atunkodev.cli.ConfigExportCommand;
import io.github.atunkodev.cli.DaemonCommand;
import io.github.atunkodev.cli.ErrorHandler;
import io.github.atunkodev.cli.ListCommand;
import io.github.atunkodev.cli.RunCommand;
import io.github.atunkodev.cli.SearchCommand;
import io.github.atunkodev.cli.ServiceFactory;
import io.github.atunkodev.tui.TuiCommand;
import io.github.atunkodev.web.WebUiCommand;
import io.github.reqstool.annotations.Requirements;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

@Command(
        name = "atunko",
        description = "OpenRewrite recipe browsing, execution, and configuration",
        mixinStandardHelpOptions = true,
        versionProvider = App.Version.class,
        subcommands = {
            TuiCommand.class,
            WebUiCommand.class,
            ListCommand.class,
            SearchCommand.class,
            RunCommand.class,
            ConfigExportCommand.class,
            DaemonCommand.class
        })
public class App implements Runnable {

    @Spec
    private CommandSpec spec;

    @Override
    @Requirements({"atunko:CLI_0001"})
    public void run() {
        spec.commandLine().getSubcommands().get("tui").execute();
    }

    /** The version stamped into the JAR; a build run from class directories has none. */
    @Requirements({"atunko:CLI_0013"})
    static final class Version implements IVersionProvider {

        @Override
        public String[] getVersion() {
            String version = App.class.getPackage().getImplementationVersion();
            return new String[] {"atunko " + (version != null ? version : "(development build)")};
        }
    }

    public static void main(String[] args) {
        int exitCode = new CommandLine(new App(), new ServiceFactory())
                .setCaseInsensitiveEnumValuesAllowed(true)
                .setExecutionExceptionHandler(new ErrorHandler())
                .execute(args);
        System.exit(exitCode);
    }
}
