package io.github.atunkodev.core.project;

import io.github.reqstool.annotations.Requirements;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

/**
 * The files a project scan depended on, as they were when it started. A file that did not exist is listed too, because
 * creating it changes the scan's result.
 */
@Requirements({"atunko:CORE_0025.4"})
public record ScanInputs(List<Path> files, InputFingerprint fingerprint) {

    /** A scan that read nothing, so it never goes stale. */
    public static final ScanInputs NONE = new ScanInputs(List.of(), InputFingerprint.empty());

    public ScanInputs {
        files = List.copyOf(files);
    }

    public static ScanInputs of(Collection<Path> files) {
        List<Path> distinct = files.stream().distinct().toList();
        return new ScanInputs(distinct, stamp(distinct));
    }

    public boolean changed() {
        return !stamp(files).equals(fingerprint);
    }

    private static InputFingerprint stamp(List<Path> files) {
        InputFingerprint.Builder builder = InputFingerprint.builder();
        files.forEach(f -> builder.file(f, true));
        return builder.build();
    }
}
