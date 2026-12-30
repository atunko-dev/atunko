package io.github.atunkodev.core.testrecipes;

import org.openrewrite.Recipe;
import org.openrewrite.Validated;

/** Fails its own validation although it declares no option, and still runs. */
public class ValidationFails extends Recipe {

    @Override
    public String getDisplayName() {
        return "Validation fails (test recipe)";
    }

    @Override
    public String getDescription() {
        return "Always reports itself invalid.";
    }

    @Override
    public Validated<Object> validate() {
        return Validated.invalid("nothing", null, "is never valid");
    }
}
