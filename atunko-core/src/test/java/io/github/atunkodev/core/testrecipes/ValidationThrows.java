package io.github.atunkodev.core.testrecipes;

import org.openrewrite.Option;
import org.openrewrite.Recipe;
import org.openrewrite.Validated;

/** Dereferences its required option in {@code validate()}, as several published recipes do. */
public class ValidationThrows extends Recipe {

    @Option(displayName = "Version", description = "A version.", example = "17")
    private final Integer version;

    public ValidationThrows() {
        this(null);
    }

    public ValidationThrows(Integer version) {
        this.version = version;
    }

    public Integer getVersion() {
        return version;
    }

    @Override
    public String getDisplayName() {
        return "Validation throws (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Throws while validating when unset.";
    }

    @Override
    public Validated<Object> validate() {
        return Validated.test("version", "must be positive", version, v -> version.intValue() > 0);
    }
}
