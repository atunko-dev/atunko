package io.github.atunkodev.testing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** A tiny on-disk Maven repository holding one recipe module that depends on a second one. */
public final class MavenRepositoryFixture {

    public static final String MODULE = "io.github.atunkodev.test:outer-recipes:1.0.0";
    public static final String OUTER_RECIPE_NAME = "io.github.atunkodev.test.OuterModuleRecipe";
    public static final String INNER_RECIPE_NAME = "io.github.atunkodev.test.InnerModuleRecipe";

    private MavenRepositoryFixture() {}

    public static Path create(Path dir) throws IOException {
        publish(dir, "inner-recipes", INNER_RECIPE_NAME, RecipeJarFixture.BUNDLED_SUB_RECIPE_NAME, "");
        publish(dir, "outer-recipes", OUTER_RECIPE_NAME, INNER_RECIPE_NAME, """
            <dependencies><dependency>
              <groupId>io.github.atunkodev.test</groupId>
              <artifactId>inner-recipes</artifactId>
              <version>1.0.0</version>
            </dependency></dependencies>\
            """);
        return dir;
    }

    private static void publish(Path repo, String artifact, String recipe, String subRecipe, String dependencies)
            throws IOException {
        Path version = Files.createDirectories(
                repo.resolve("io/github/atunkodev/test").resolve(artifact).resolve("1.0.0"));
        Path jar = RecipeJarFixture.create(version, recipe, subRecipe);
        Files.move(jar, version.resolve(artifact + "-1.0.0.jar"));
        String pom = """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>io.github.atunkodev.test</groupId>
              <artifactId>%s</artifactId>
              <version>1.0.0</version>
              %s
            </project>
            """.formatted(artifact, dependencies);
        Files.writeString(version.resolve(artifact + "-1.0.0.pom"), pom, StandardCharsets.UTF_8);
    }
}
