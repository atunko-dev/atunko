package io.github.atunkodev.daemon;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.reqstool.annotations.SVCs;
import org.junit.jupiter.api.Test;

class AtunkoVersionTest {

    @Test
    @SVCs({"atunko:SVC_CORE_0023.10"})
    void aSnapshotVersionCarriesTheBuild() {
        assertThat(AtunkoVersion.identity("0.1.0-SNAPSHOT")).matches("0\\.1\\.0-SNAPSHOT\\+[0-9a-f]+");
    }

    @Test
    @SVCs({"atunko:SVC_CORE_0023.10"})
    void aReleaseVersionIsUsedAsIs() {
        assertThat(AtunkoVersion.identity("1.2.3")).isEqualTo("1.2.3");
    }
}
