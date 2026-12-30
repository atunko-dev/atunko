package io.github.atunkodev.core.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.atunkodev.core.config.RecipeEntry;
import io.github.atunkodev.core.project.ProjectInfo;
import io.github.atunkodev.core.project.ProjectSourceParser;
import io.github.reqstool.annotations.SVCs;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.Checksum;
import org.openrewrite.Tree;
import org.openrewrite.binary.Binary;
import org.openrewrite.marker.Markers;

@SVCs({"atunko:SVC_CORE_0024.7"})
class FileContentTest {

    @TempDir
    Path dir;

    @Test
    void changedFileKeepsItsEncoding() throws Exception {
        Path file = dir.resolve("messages.properties");
        Files.write(file, "old.key=Größe\n".getBytes(StandardCharsets.ISO_8859_1));

        renameKey();

        assertThat(Files.readAllBytes(file)).isEqualTo("new.key=Größe\n".getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void changedFileKeepsItsByteOrderMark() throws Exception {
        Path file = dir.resolve("messages.properties");
        Files.writeString(file, "\uFEFFold.key=Größe\n");

        renameKey();

        assertThat(Files.readString(file)).isEqualTo("\uFEFFnew.key=Größe\n");
    }

    @Test
    void binaryContentIsWrittenByteForByte() throws Exception {
        byte[] bytes = {0, (byte) 0xFF, 'P', 'K', (byte) 0x80};
        Binary binary =
                new Binary(Tree.randomId(), Path.of("wrapper.jar"), Markers.EMPTY, null, (Checksum) null, bytes);

        FileContent content = FileContent.of(binary);
        FileChange change =
                new FileChange(Path.of("wrapper.jar"), null, content.text(), null, List.of(), content.raw());
        new ChangeApplier().apply(dir, List.of(change));

        assertThat(content.text()).isEqualTo("Binary file, 5 bytes\n");
        assertThat(Files.readAllBytes(dir.resolve("wrapper.jar"))).isEqualTo(bytes);
    }

    private void renameKey() {
        RecipeEntry recipe = new RecipeEntry(
                "org.openrewrite.properties.ChangePropertyKey",
                Map.of("oldPropertyKey", "old.key", "newPropertyKey", "new.key"),
                null);
        var sources = new ProjectSourceParser().parse(dir, ProjectInfo.ofDirectory(dir, null));
        List<FileChange> changes = new RecipeExecutionEngine()
                .execute(List.of(recipe), sources)
                .orThrow()
                .changes();
        new ChangeApplier().apply(dir, changes);
    }
}
