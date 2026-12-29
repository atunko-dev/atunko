package io.github.atunkodev.core.recipe;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.atunkodev.core.config.ConfigDirs;
import io.github.atunkodev.core.config.ConfigExportService;
import io.github.atunkodev.core.config.ConfigExportService.ExportMode;
import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.config.RunConfig;
import io.github.atunkodev.testing.MavenRepositoryFixture;
import io.github.reqstool.annotations.SVCs;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecipeModulesTest {

    @TempDir
    Path tempDir;

    private String previousConfigDir;
    private String previousCacheDir;
    private Path repository;

    @BeforeEach
    void isolate() throws IOException {
        previousConfigDir = System.getProperty(ConfigDirs.CONFIG_DIR_PROPERTY);
        previousCacheDir = System.getProperty(ConfigDirs.CACHE_DIR_PROPERTY);
        System.setProperty(
                ConfigDirs.CONFIG_DIR_PROPERTY, tempDir.resolve("config").toString());
        System.setProperty(
                ConfigDirs.CACHE_DIR_PROPERTY, tempDir.resolve("cache").toString());
        repository = MavenRepositoryFixture.create(tempDir.resolve("repo"));
    }

    @AfterEach
    void restore() {
        restore(ConfigDirs.CONFIG_DIR_PROPERTY, previousConfigDir);
        restore(ConfigDirs.CACHE_DIR_PROPERTY, previousCacheDir);
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    private void writeModules(String yaml) throws IOException {
        Path file = ConfigDirs.recipeModulesFile();
        Files.createDirectories(file.getParent());
        Files.writeString(file, yaml);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0027.1"})
    void configuredModuleAndItsDependencyAreDiscoveredAsUserRecipes() throws IOException {
        writeModules(
                "repositories:\n  - " + repository.toUri() + "\nmodules:\n  - " + MavenRepositoryFixture.MODULE + "\n");

        EnvironmentProvider provider = new EnvironmentProvider();

        assertThat(provider.loadWarnings()).isEmpty();
        assertThat(provider.userRecipeNames())
                .containsExactlyInAnyOrder(
                        MavenRepositoryFixture.OUTER_RECIPE_NAME, MavenRepositoryFixture.INNER_RECIPE_NAME);
        assertThat(provider.get()
                        .activateRecipes(MavenRepositoryFixture.OUTER_RECIPE_NAME)
                        .getRecipeList())
                .isNotEmpty();
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0009.2", "atunko:SVC_CORE_0027.1"})
    void exportDeclaresTheConfiguredModuleOfARecipe() throws IOException {
        writeModules("repositories:\n  - {id: team, url: \"" + repository.toUri() + "\"}\nmodules:\n  - "
                + MavenRepositoryFixture.MODULE + "\n");
        RunConfig config = new RunConfig(List.of(new RecipeEntry(MavenRepositoryFixture.OUTER_RECIPE_NAME)));

        assertThat(new ConfigExportService().exportToGradle(config))
                .contains("rewrite(\"" + MavenRepositoryFixture.MODULE + "\")")
                .doesNotContain("by hand");
        assertThat(new ConfigExportService().exportToGradle(config, ExportMode.FULL))
                .contains("maven { url = '" + repository.toUri() + "' }");
        assertThat(new ConfigExportService().exportToMaven(config, ExportMode.FULL))
                .contains("<pluginRepositories>", "<id>team</id>", "<url>" + repository.toUri() + "</url>");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0027.1"})
    void downloadUsesServerCredentialsFromMavenSettingsAndIsRemembered() throws IOException {
        HttpServer server =
                serve("Basic " + Base64.getEncoder().encodeToString("me:secret".getBytes(StandardCharsets.UTF_8)));
        Path settings = Files.writeString(
                tempDir.resolve("settings.xml"),
                "<settings><servers><server><id>private</id><username>me</username><password>secret</password>"
                        + "</server></servers></settings>");
        RecipeModulesConfig config = new RecipeModulesConfig(
                List.of(new RecipeModulesConfig.Repository(
                        "private", "http://localhost:" + server.getAddress().getPort() + "/")),
                List.of(MavenRepositoryFixture.MODULE));
        RecipeModuleResolver resolver = new RecipeModuleResolver(tempDir.resolve("cache"), settings);

        RecipeModuleResolver.Resolution first;
        try {
            first = resolver.resolve(config);
        } finally {
            server.stop(0);
        }
        RecipeModuleResolver.Resolution offline = resolver.resolve(config);

        assertThat(first.warnings()).isEmpty();
        assertThat(first.jars()).hasSize(2);
        assertThat(offline.jars()).isEqualTo(first.jars());
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0027.2"})
    void unresolvableModuleWarnsAndTheOthersStillLoad() throws IOException {
        writeModules("repositories:\n  - " + repository.toUri() + "\nmodules:\n  - " + MavenRepositoryFixture.MODULE
                + "\n  - io.github.atunkodev.test:missing:1.0.0\n  - not-a-coordinate\n");

        EnvironmentProvider provider = new EnvironmentProvider();

        assertThat(provider.userRecipeNames()).contains(MavenRepositoryFixture.OUTER_RECIPE_NAME);
        assertThat(provider.loadWarnings())
                .anySatisfy(w -> assertThat(w).contains("missing"))
                .anySatisfy(w -> assertThat(w).contains("not-a-coordinate"));
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0027.2"})
    void malformedFileWarnsAndYieldsNoModules() throws IOException {
        writeModules("modules: [");
        List<String> warnings = new ArrayList<>();

        RecipeModulesConfig config = RecipeModulesConfig.read(ConfigDirs.recipeModulesFile(), warnings);

        assertThat(config.modules()).isEmpty();
        assertThat(warnings).hasSize(1);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0027.2"})
    void modulesThatAreNotAListWarn() throws IOException {
        writeModules("modules: " + MavenRepositoryFixture.MODULE + "\n");
        List<String> warnings = new ArrayList<>();

        RecipeModulesConfig config = RecipeModulesConfig.read(ConfigDirs.recipeModulesFile(), warnings);

        assertThat(config.modules()).isEmpty();
        assertThat(warnings).singleElement().satisfies(w -> assertThat(w).contains("expected a list"));
    }

    private HttpServer serve(String authorization) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            Path file = repository.resolve(exchange.getRequestURI().getPath().substring(1));
            if (!authorization.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"repo\"");
                exchange.sendResponseHeaders(401, -1);
            } else if (!Files.isRegularFile(file)) {
                exchange.sendResponseHeaders(404, -1);
            } else {
                byte[] body = Files.readAllBytes(file);
                exchange.sendResponseHeaders(200, "HEAD".equals(exchange.getRequestMethod()) ? -1 : body.length);
                if (!"HEAD".equals(exchange.getRequestMethod())) {
                    exchange.getResponseBody().write(body);
                }
            }
            exchange.close();
        });
        server.start();
        return server;
    }
}
