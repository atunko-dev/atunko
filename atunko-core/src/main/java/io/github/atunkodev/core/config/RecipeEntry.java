package io.github.atunkodev.core.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RecipeEntry(
        String name,
        @Nullable Map<String, Object> options,
        @Nullable List<String> exclude,
        /*
         * Which part of a composite to run: child positions from the composite down, as flattening produces them.
         * Only meaningful for the run at hand, so it is never saved.
         */
        @JsonIgnore @Nullable List<Integer> step) {

    public RecipeEntry(String name, @Nullable Map<String, Object> options, @Nullable List<String> exclude) {
        this(name, options, exclude, null);
    }

    public RecipeEntry(String name) {
        this(name, null, null);
    }
}
