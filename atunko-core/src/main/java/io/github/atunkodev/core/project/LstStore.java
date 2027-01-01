package io.github.atunkodev.core.project;

import io.github.atunkodev.core.config.ConfigDirs;
import io.github.atunkodev.core.lst.LstCodec;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.CodeSource;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.openrewrite.SourceFile;
import org.openrewrite.java.JavaParser;

/**
 * Parsed sources kept on disk, so that the next process does not have to parse an unchanged project again.
 *
 * <p>An entry is found by a key over everything the parse read: the project's files and their content, the class path,
 * and the atunko, OpenRewrite and Java builds that parsed them. Anything else gives another key. Each project keeps one
 * entry. A failure to read or write it is never fatal, it only costs a parse.
 *
 * <p>The entries hold the project's source code and are read back into whatever classes they name, so only their owner
 * may access the directory.
 */
@Requirements({"atunko:CORE_0028", "atunko:CORE_0028.1", "atunko:CORE_0028.2", "atunko:CORE_0028.4"})
final class LstStore {

    /** Raise when what is stored, or how, changes in a way the jar stamps below would not show. */
    private static final String FORMAT = "1";

    private static final Logger LOG = Logger.getLogger(LstStore.class.getName());

    private final Path dir;
    private final LstCodec codec = new LstCodec(LstCodec.Encoding.SMILE, true);

    LstStore(Path dir) {
        this.dir = dir;
    }

    static LstStore inCacheDir() {
        return new LstStore(ConfigDirs.cacheDir().resolve("lst"));
    }

    /** The key of the project as it is now, or empty when it cannot be told. */
    Optional<String> key(Path root, ProjectInfo project) {
        try {
            MessageDigest digest = sha256();
            add(digest, FORMAT, System.getProperty("java.version"), root.toString());
            add(digest, Boolean.toString(project.wholeDirectory()));
            for (Class<?> type : List.of(LstStore.class, SourceFile.class, JavaParser.class)) {
                add(digest, buildStamp(type));
            }
            Set<Path> files = new LinkedHashSet<>(project.files());
            for (Path buildFile : project.buildFiles()) {
                if (Files.isRegularFile(buildFile)) {
                    Path real = ProjectInfo.realPath(buildFile);
                    add(digest, "build", real.toString());
                    files.add(real);
                }
            }
            for (Path file : files) {
                addContent(digest, file);
            }
            // What the scan read can lie outside the project, like a parent pom, and need not exist.
            for (Path input : project.scanInputs().files()) {
                if (Files.isRegularFile(input)) {
                    addContent(digest, input);
                } else {
                    add(digest, input.toString(), "absent");
                }
            }
            for (Path entry : Stream.concat(project.classpath().stream(), project.compiledDirs().stream())
                    .toList()) {
                InputFingerprint stamps =
                        InputFingerprint.builder().fileOrTree(entry, false).build();
                add(digest, entry.toString());
                stamps.stamps().entrySet().stream()
                        .map(e -> e.getKey() + " " + e.getValue().size() + " "
                                + e.getValue().lastModifiedMillis())
                        .sorted()
                        .forEach(stamp -> add(digest, stamp));
            }
            return Optional.of(HexFormat.of().formatHex(digest.digest()));
        } catch (IOException | UncheckedIOException e) {
            LOG.log(Level.FINE, "Not caching the parse of " + root, e);
            return Optional.empty();
        }
    }

    /**
     * The size and modification time of everything the key covers but the class path. A file edited and reverted while
     * it was parsed has its old content again, but not its old time.
     */
    String stamp(ProjectInfo project) {
        StringBuilder stamp = new StringBuilder();
        Set<Path> files = new LinkedHashSet<>(project.files());
        files.addAll(project.buildFiles());
        files.addAll(project.scanInputs().files());
        for (Path file : files) {
            try {
                BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
                stamp.append(file)
                        .append(' ')
                        .append(attributes.size())
                        .append(' ')
                        .append(attributes.lastModifiedTime())
                        .append('\n');
            } catch (IOException e) {
                stamp.append(file).append(" absent\n");
            }
        }
        return stamp.toString();
    }

    Optional<ParsedSources> load(Path root, String key) {
        Path entry = entryDir(root);
        Path sources = entry.resolve(key + ".lst");
        if (!Files.isRegularFile(sources)) {
            return Optional.empty();
        }
        try {
            requirePrivate(dir);
            requirePrivate(entry);
            Set<SourceCapability> capabilities = EnumSet.noneOf(SourceCapability.class);
            Files.readAllLines(entry.resolve(key + ".capabilities"))
                    .forEach(name -> capabilities.add(SourceCapability.valueOf(name)));
            return Optional.of(new ParsedSources(codec.read(sources), capabilities));
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Cannot read the saved parse of " + root + ", parsing again", e);
            return Optional.empty();
        }
    }

    void save(Path root, String key, ParsedSources parsed) {
        Path entry = entryDir(root);
        try {
            createPrivate(dir);
            createPrivate(entry);
            Path capabilities = Files.createTempFile(entry, "tmp", ".capabilities");
            Path sources = Files.createTempFile(entry, "tmp", ".lst");
            try {
                Files.write(
                        capabilities,
                        parsed.capabilities().stream().map(Enum::name).toList());
                codec.write(new ArrayList<>(parsed.sources()), sources);
                // The sources appear last: whoever finds them finds the whole entry.
                Files.move(capabilities, entry.resolve(key + ".capabilities"), StandardCopyOption.ATOMIC_MOVE);
                Files.move(sources, entry.resolve(key + ".lst"), StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(capabilities);
                Files.deleteIfExists(sources);
            }
            removeOtherEntries(entry, key);
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Cannot save the parse of " + root, e);
        }
    }

    private static void removeOtherEntries(Path entry, String key) throws IOException {
        List<Path> others;
        try (Stream<Path> files = Files.list(entry)) {
            others = files.filter(f -> {
                        String name = f.getFileName().toString();
                        // Temporary files belong to whoever is writing them right now.
                        return !name.startsWith("tmp") && !name.startsWith(key);
                    })
                    .toList();
        }
        for (Path other : others) {
            Files.deleteIfExists(other);
        }
    }

    private Path entryDir(Path root) {
        MessageDigest digest = sha256();
        add(digest, root.toString());
        return dir.resolve(HexFormat.of().formatHex(digest.digest()).substring(0, 32));
    }

    static void createPrivate(Path directory) throws IOException {
        Files.createDirectories(directory.getParent());
        try {
            if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createDirectory(
                        directory, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            } else {
                Files.createDirectory(directory);
            }
        } catch (FileAlreadyExistsException e) {
            LOG.log(Level.FINEST, "Already there: " + directory, e);
        }
        requirePrivate(directory);
    }

    /**
     * Fails unless the directory is a real one that only the current user can access: what is read from it is trusted,
     * and files in it are deleted.
     */
    static void requirePrivate(Path directory) throws IOException {
        if (!directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        PosixFileAttributes attributes =
                Files.readAttributes(directory, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        boolean own = attributes.isDirectory()
                && PosixFilePermissions.toString(attributes.permissions()).endsWith("------");
        if (own) {
            // Whoever creates a file owns it: the directory has to belong to the same user.
            Path probe = Files.createTempFile(directory, "tmp", ".owner");
            try {
                own = Files.getOwner(probe).equals(attributes.owner());
            } finally {
                Files.delete(probe);
            }
        }
        if (!own) {
            throw new IOException("Not a directory only you can access: " + directory);
        }
    }

    /** Tells one build of the jar or class directory a class came from apart from the next. */
    static String buildStamp(Class<?> type) throws IOException {
        CodeSource source = type.getProtectionDomain().getCodeSource();
        if (source == null) {
            return type.getName();
        }
        try {
            Path location = Path.of(source.getLocation().toURI());
            InputFingerprint stamps =
                    InputFingerprint.builder().fileOrTree(location, false).build();
            long newest = stamps.stamps().values().stream()
                    .mapToLong(InputFingerprint.FileStamp::lastModifiedMillis)
                    .max()
                    .orElse(0);
            long size = stamps.stamps().values().stream()
                    .mapToLong(InputFingerprint.FileStamp::size)
                    .sum();
            return location + " " + size + " " + newest;
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
    }

    private static void addContent(MessageDigest digest, Path file) throws IOException {
        add(digest, file.toString(), Long.toString(Files.size(file)));
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(file)) {
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
            }
        }
    }

    private static void add(MessageDigest digest, String... values) {
        for (String value : values) {
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
