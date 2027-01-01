package io.github.atunkodev.core.project;

import io.github.atunkodev.core.config.ConfigDirs;
import io.github.atunkodev.core.lst.LstCodec;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Build scans kept on disk, so that the next process does not have to ask Gradle or Maven again.
 *
 * <p>A saved scan is used only while everything it can be seen to depend on is unchanged: the build's files, the local
 * jars and source directories of the project, the user's build settings and the class path. What cannot be seen, such
 * as a newer version behind a snapshot or a version range, is bounded by an expiry. A failure to read or write is never
 * fatal, it only costs a scan.
 */
@Requirements({"atunko:CORE_0029", "atunko:CORE_0029.1", "atunko:CORE_0029.2"})
public final class ScanCache {

    /** Set to {@code true} to scan the build every time. */
    public static final String DISABLE_PROPERTY = "atunko.scan.cache.disabled";

    /** As long as Gradle itself trusts a snapshot or a version range it has resolved. */
    static final Duration MAX_AGE = Duration.ofHours(24);

    /** Raise when the stored format changes in a way the jar stamps would not show. */
    private static final String FORMAT = "1";

    /** The coarsest file times in common use, those of FAT. */
    private static final Duration TIMESTAMP_PRECISION = Duration.ofSeconds(2);

    /** Where source directories are looked for by convention, relative to a module. */
    private static final List<String> SOURCE_PARENTS =
            List.of("src", "target/generated-sources", "target/generated-test-sources");

    private static final Logger LOG = Logger.getLogger(ScanCache.class.getName());

    record Entry(long scannedAt, String before, String after, ProjectInfo project) {}

    private final Path dir;
    private final Path userHome;
    private final Clock clock;
    private final LstCodec codec = new LstCodec(LstCodec.Encoding.SMILE, true);

    ScanCache(Path dir, Path userHome, Clock clock) {
        this.dir = dir;
        this.userHome = userHome;
        this.clock = clock;
    }

    /** The saved scan of the project if it still holds, otherwise a new one from {@code scanner}. */
    public static ProjectInfo scan(Path projectDir, ProjectScanner scanner) {
        if (Boolean.getBoolean(DISABLE_PROPERTY)) {
            return scanner.scan(projectDir);
        }
        return new ScanCache(
                        ConfigDirs.cacheDir().resolve("scan"),
                        Path.of(System.getProperty("user.home")),
                        Clock.systemUTC())
                .cached(projectDir, scanner);
    }

    ProjectInfo cached(Path projectDir, ProjectScanner scanner) {
        Path root = ProjectInfo.realPath(projectDir);
        Path file = dir.resolve(hex(sha256().digest(root.toString().getBytes(StandardCharsets.UTF_8))) + ".scan");
        String before;
        try {
            // Taken before the scan: a file edited while the build is read makes the saved scan stale.
            before = buildStamp(root);
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.FINE, "Not caching the scan of " + root, e);
            return scanner.scan(projectDir);
        }
        ProjectInfo saved = load(file, before);
        if (saved != null) {
            return saved;
        }
        FileTime started = now();
        ProjectInfo scanned = scanner.scan(projectDir);
        // A scan with a warning is missing something that the next attempt may get.
        if (scanned.warning() == null) {
            save(file, before, started, scanned);
        }
        return scanned;
    }

    /** The time as the file system tells it, or {@code null} when it cannot be asked. */
    private FileTime now() {
        try {
            LstStore.createPrivate(dir);
            Path probe = Files.createTempFile(dir, "tmp", ".time");
            try {
                return Files.getLastModifiedTime(probe);
            } finally {
                Files.delete(probe);
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "Cannot write to " + dir, e);
            return null;
        }
    }

    private ProjectInfo load(Path file, String before) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            LstStore.requirePrivate(dir);
            Entry entry = codec.readValue(file, Entry.class);
            long age = clock.millis() - entry.scannedAt();
            boolean holds = age >= 0
                    && age < MAX_AGE.toMillis()
                    && entry.before().equals(before)
                    && !entry.project().scanInputs().changed()
                    && entry.after().equals(resultStamp(entry.project()));
            return holds ? entry.project() : null;
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Cannot read the saved build scan " + file + ", scanning again", e);
            return null;
        }
    }

    private void save(Path file, String before, FileTime started, ProjectInfo project) {
        try {
            // A source directory that appeared during the scan may be missing from its result. Stamped before the
            // check:
            // one that appears in between is then either noticed here or not part of the stamp.
            String after = resultStamp(project);
            if (started == null || directoriesChangedSince(started, project)) {
                return;
            }
            Path temporary = Files.createTempFile(dir, "tmp", ".scan");
            try {
                codec.writeValue(new Entry(clock.millis(), before, after, project), temporary);
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Cannot save the build scan " + file, e);
        }
    }

    /** What can be told before scanning: atunko and Java, the user's build settings and the project's build files. */
    private String buildStamp(Path root) throws IOException {
        MessageDigest digest = sha256();
        add(digest, FORMAT, System.getProperty("java.version"), root.toString());
        add(digest, System.getProperty(GradleProjectScanner.MODEL_REPOSITORY_PROPERTY, ""));
        add(digest, LstStore.buildStamp(ScanCache.class), LstStore.buildStamp(org.openrewrite.SourceFile.class));

        List<Path> files = new ArrayList<>();
        ProjectInfo.ofDirectory(root, null).files().stream()
                .filter(f -> isBuildInput(root.relativize(f)))
                .forEach(files::add);
        files.addAll(filesBelow(root.resolve(".mvn")));
        files.add(userHome.resolve(".m2/settings.xml"));
        files.add(userHome.resolve(".m2/toolchains.xml"));
        String configured = System.getenv("GRADLE_USER_HOME");
        Path gradleHome = configured == null ? userHome.resolve(".gradle") : Path.of(configured);
        files.add(gradleHome.resolve("gradle.properties"));
        files.add(gradleHome.resolve("init.gradle"));
        files.add(gradleHome.resolve("init.gradle.kts"));
        files.addAll(filesBelow(gradleHome.resolve("init.d")));

        InputFingerprint.Builder contents = InputFingerprint.builder();
        InputFingerprint.Builder jars = InputFingerprint.builder();
        files.forEach(f -> (f.toString().endsWith(".jar") ? jars : contents)
                .file(f, !f.toString().endsWith(".jar")));
        add(digest, contents.build());
        add(digest, jars.build());
        return hex(digest.digest());
    }

    /** What depends on the result of the scan: its class path and which source directories are there. */
    private static String resultStamp(ProjectInfo project) throws IOException {
        MessageDigest digest = sha256();
        for (Path entry : project.classpath()) {
            add(digest, entry.toString(), Boolean.toString(Files.exists(entry)));
            add(digest, InputFingerprint.builder().fileOrTree(entry, false).build());
        }
        // Build files can lie outside the project, like the script of a subproject next to it.
        InputFingerprint.Builder buildFiles = InputFingerprint.builder();
        project.buildFiles().forEach(f -> buildFiles.file(f, true));
        add(digest, buildFiles.build());
        for (ProjectModule module : project.modules()) {
            // A source set or generated sources that appear later change what a scan would list.
            for (String parent : SOURCE_PARENTS) {
                for (Path child : directories(module.dir().resolve(parent))) {
                    add(digest, child.toString());
                    add(digest, Boolean.toString(Files.isDirectory(child.resolve("java"))));
                    add(digest, Boolean.toString(Files.isDirectory(child.resolve("kotlin"))));
                    add(digest, Boolean.toString(Files.isDirectory(child.resolve("resources"))));
                }
            }
        }
        project.allSourceAndResourceDirs().forEach(d -> add(digest, d + " " + Files.isDirectory(d)));
        return hex(digest.digest());
    }

    /** Whether a directory was created in the places where a scan looks for source directories. */
    private static boolean directoriesChangedSince(FileTime time, ProjectInfo project) throws IOException {
        // The project may be on a file system that keeps coarser times than the one the time was taken from.
        FileTime earliest = FileTime.from(time.toInstant().minus(TIMESTAMP_PRECISION));
        for (ProjectModule module : project.modules()) {
            for (String parent : SOURCE_PARENTS) {
                Path dir = module.dir().resolve(parent);
                if (!Files.isDirectory(dir)) {
                    continue;
                }
                List<Path> watched = new ArrayList<>(directories(dir));
                watched.add(dir);
                for (Path directory : watched) {
                    if (Files.getLastModifiedTime(directory).compareTo(earliest) >= 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isBuildInput(Path relative) {
        String name = relative.getFileName().toString();
        for (Path segment : relative) {
            String directory = segment.toString();
            if ("buildSrc".equals(directory) || "build-logic".equals(directory)) {
                return true;
            }
        }
        return name.equals("pom.xml")
                || name.equals("gradle.properties")
                || name.equals("gradle-wrapper.properties")
                || name.endsWith(".gradle")
                || name.endsWith(".gradle.kts")
                || name.endsWith(".versions.toml")
                || name.endsWith(".lockfile")
                || name.endsWith(".jar");
    }

    private static List<Path> filesBelow(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile).sorted().toList();
        }
    }

    private static List<Path> directories(Path parent) throws IOException {
        if (!Files.isDirectory(parent)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(parent)) {
            return children.filter(Files::isDirectory).sorted().toList();
        }
    }

    private static void add(MessageDigest digest, InputFingerprint fingerprint) {
        fingerprint.stamps().entrySet().stream()
                // Content decides where it was read; a file saved again unchanged keeps the scan.
                .map(e -> e.getKey() + " " + e.getValue().size() + " "
                        + (e.getValue().contentCrc() == InputFingerprint.STAT_ONLY
                                ? e.getValue().lastModifiedMillis()
                                : e.getValue().contentCrc()))
                .sorted()
                .forEach(stamp -> add(digest, stamp));
    }

    private static void add(MessageDigest digest, String... values) {
        for (String value : values) {
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
        }
    }

    private static String hex(byte[] digest) {
        return HexFormat.of().formatHex(digest).substring(0, 32);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
