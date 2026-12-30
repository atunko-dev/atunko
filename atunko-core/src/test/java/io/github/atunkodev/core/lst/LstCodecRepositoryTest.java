package io.github.atunkodev.core.lst;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.reqstool.annotations.SVCs;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openrewrite.maven.tree.MavenRepository;

class LstCodecRepositoryTest {

    private final LstCodec codec = new LstCodec(LstCodec.Encoding.SMILE, true);

    @TempDir
    Path temp;

    @Test
    @SVCs({"atunko:SVC_CORE_0028"})
    void readsBackADeclaredRepository() {
        MavenRepository repository =
                new MavenRepository("internal", "https://repo.example.com/maven", "true", "false", null, null, null);

        codec.writeValue(repository, temp.resolve("repository"));

        assertThat(codec.readValue(temp.resolve("repository"), MavenRepository.class))
                .isEqualTo(repository);
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0028.4"})
    void writesNoRepositoryPassword() {
        MavenRepository repository = new MavenRepository(
                "internal", "https://repo.example.com/maven", "true", "false", "user", "secret", null);

        assertThatThrownBy(() -> codec.writeValue(repository, temp.resolve("repository")))
                .hasStackTraceContaining("Not writing a repository password");
    }
}
