package io.github.atunkodev.core.engine;

import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.jspecify.annotations.Nullable;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.PrintOutputCapture;
import org.openrewrite.SourceFile;
import org.openrewrite.binary.Binary;
import org.openrewrite.quark.Quark;
import org.openrewrite.remote.Remote;

/**
 * What a source file holds.
 *
 * @param text the text, or a description of a binary file
 * @param raw the bytes to write, Base64-encoded, unless they are {@code text} in UTF-8
 */
@Requirements({"atunko:CORE_0024.7"})
record FileContent(String text, @Nullable String raw) {

    private static final String BYTE_ORDER_MARK = "\uFEFF";

    static FileContent of(SourceFile file) {
        if (file instanceof Remote remote) {
            try (InputStream in = remote.getInputStream(new InMemoryExecutionContext())) {
                return binary(in.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        if (file instanceof Binary binary) {
            return binary(binary.getBytes());
        }
        String text = print(file);
        Charset charset = file.getCharset() != null ? file.getCharset() : StandardCharsets.UTF_8;
        if (charset.equals(StandardCharsets.UTF_8) && !file.isCharsetBomMarked()) {
            return new FileContent(text, null);
        }
        // Whether the parser leaves the mark in the text differs between file types.
        String content = file.isCharsetBomMarked() && !text.startsWith(BYTE_ORDER_MARK) ? BYTE_ORDER_MARK + text : text;
        return new FileContent(text, encode(content.getBytes(charset)));
    }

    /** The text of a file as it is shown to the user; does not fetch the content of remote files. */
    static String describe(SourceFile file) {
        return file instanceof Quark || file instanceof Binary || file instanceof Remote
                ? "Binary file\n"
                : print(file);
    }

    /** Prints search results, which are the output of a search recipe, but not the warnings of a recipe. */
    @Requirements({"atunko:CORE_0024.8"})
    private static String print(SourceFile file) {
        return file.printAll(new PrintOutputCapture<>(0, PrintOutputCapture.MarkerPrinter.SEARCH_MARKERS_ONLY));
    }

    private static FileContent binary(byte[] bytes) {
        return new FileContent("Binary file, " + bytes.length + " bytes\n", encode(bytes));
    }

    private static String encode(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
