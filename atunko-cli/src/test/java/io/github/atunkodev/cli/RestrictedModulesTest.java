package io.github.atunkodev.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import java.io.File;
import java.util.Arrays;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class RestrictedModulesTest {

    private static final Pattern RESTRICTED = Pattern.compile("rewrite-(apache|github-actions|hibernate|jenkins|joda"
            + "|logging-frameworks|micrometer|migrate-java|spring|static-analysis|testing-frameworks)-\\d.*\\.jar");

    @Test
    @SVCs({"atunko:SVC_CORE_0027"})
    void runtimeClasspathHoldsNoRestrictedRecipeModule() {
        String classpath = System.getProperty("java.class.path");

        assertThat(Arrays.stream(classpath.split(File.pathSeparator, -1)).map(p -> new File(p).getName()))
                .anyMatch(name -> name.startsWith("rewrite-core-"))
                .noneMatch(name -> RESTRICTED.matcher(name).matches());
    }
}
