package io.github.atunkodev.core.recipe;

import java.util.Arrays;
import java.util.List;

/** How the text a user types for a recipe option is read. */
public final class OptionValues {

    private OptionValues() {}

    /** Declared types that hold several values: {@code List}, {@code Set} and {@code String[]}. */
    public static boolean isListType(String type) {
        return "List".equals(type) || "Set".equals(type) || type.endsWith("[]");
    }

    /** Splits at commas, except within parentheses: method patterns such as {@code A foo(int, int)} contain commas. */
    public static List<String> splitList(String text) {
        return Arrays.stream(text.split(",(?![^(]*\\))"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
