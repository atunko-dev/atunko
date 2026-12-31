package io.github.atunkodev.core.lst;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamWriteConstraints;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.KeyDeserializer;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.cfg.MapperConfig;
import com.fasterxml.jackson.databind.deser.std.FromStringDeserializer;
import com.fasterxml.jackson.databind.introspect.Annotated;
import com.fasterxml.jackson.databind.introspect.AnnotatedConstructor;
import com.fasterxml.jackson.databind.introspect.NopAnnotationIntrospector;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.dataformat.smile.SmileFactory;
import com.fasterxml.jackson.dataformat.smile.SmileGenerator;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.module.paramnames.ParameterNamesModule;
import io.github.reqstool.annotations.Requirements;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.openrewrite.SourceFile;
import org.openrewrite.maven.tree.MavenRepository;

/**
 * Writes parsed LSTs to a file and reads them back without parsing.
 *
 * <p>Spike code (CORE_0026): it relies on OpenRewrite's fields and constructors, which are not a public contract, and
 * a file written with one OpenRewrite version must not be read with another.
 */
@Requirements({"atunko:CORE_0026", "atunko:CORE_0026.1"})
public class LstCodec {

    /** How the tree is encoded on disk. */
    public enum Encoding {
        JSON,
        SMILE
    }

    // LSTs nest far deeper than Jackson's and the JVM's defaults allow for.
    private static final int MAX_DEPTH = 100_000;
    private static final long STACK_BYTES = 256L * 1024 * 1024;

    private static final TypeReference<List<SourceFile>> SOURCES = new TypeReference<>() {};

    private final ObjectMapper mapper;
    private final boolean gzip;

    public LstCodec(Encoding encoding, boolean gzip) {
        this.mapper = mapper(encoding);
        this.gzip = gzip;
    }

    /** Writes all sources as one document, so that type objects shared between files are stored once. */
    public void write(List<SourceFile> sources, Path file) {
        onDeepStack(() -> {
            try (OutputStream raw = new BufferedOutputStream(Files.newOutputStream(file));
                    OutputStream out = gzip ? new GZIPOutputStream(raw) : raw) {
                mapper.writerFor(SOURCES).writeValue(out, sources);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return null;
        });
    }

    public List<SourceFile> read(Path file) {
        return onDeepStack(() -> {
            try (InputStream raw = new BufferedInputStream(Files.newInputStream(file));
                    InputStream in = gzip ? new GZIPInputStream(raw) : raw) {
                return mapper.readerFor(SOURCES).readValue(in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** Writes any value made of OpenRewrite objects, such as the markers of a project. */
    public void writeValue(Object value, Path file) {
        onDeepStack(() -> {
            try (OutputStream raw = new BufferedOutputStream(Files.newOutputStream(file));
                    OutputStream out = gzip ? new GZIPOutputStream(raw) : raw) {
                mapper.writeValue(out, value);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return null;
        });
    }

    public <T> T readValue(Path file, Class<T> type) {
        return onDeepStack(() -> {
            try (InputStream raw = new BufferedInputStream(Files.newInputStream(file));
                    InputStream in = gzip ? new GZIPInputStream(raw) : raw) {
                return mapper.readValue(in, type);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private interface Task<T> {
        T run();
    }

    private static <T> T onDeepStack(Task<T> task) {
        FutureTask<T> future = new FutureTask<>(task::run);
        Thread thread = new Thread(null, future, "lst-codec", STACK_BYTES);
        thread.start();
        // Waits through interrupts: returning early would leave the worker writing a file the caller thinks is done.
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return future.get();
                } catch (InterruptedException e) {
                    interrupted = true;
                } catch (ExecutionException e) {
                    throw new IllegalStateException("Cannot read or write LSTs", e.getCause());
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static ObjectMapper mapper(Encoding encoding) {
        JsonFactory factory = encoding == Encoding.SMILE
                ? SmileFactory.builder()
                        .enable(SmileGenerator.Feature.CHECK_SHARED_STRING_VALUES)
                        .build()
                : new JsonFactory();
        factory.setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(MAX_DEPTH)
                .maxStringLength(Integer.MAX_VALUE)
                .build());
        factory.setStreamWriteConstraints(
                StreamWriteConstraints.builder().maxNestingDepth(MAX_DEPTH).build());

        ObjectMapper mapper = JsonMapper.builder(factory)
                .enable(MapperFeature.PROPAGATE_TRANSIENT_MARKER)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                .addModule(new ParameterNamesModule())
                .addModule(new JavaTimeModule())
                .build();
        mapper.setVisibility(PropertyAccessor.ALL, Visibility.NONE);
        mapper.setVisibility(PropertyAccessor.FIELD, Visibility.ANY);
        mapper.registerModule(new LstModule());
        return mapper;
    }

    private static final class LstModule extends SimpleModule {
        private static final long serialVersionUID = 1L;

        LstModule() {
            // Jackson's own Path support writes absolute file URIs; source paths must stay relative.
            addSerializer(Path.class, new ToStringSerializer(Path.class));
            addKeyDeserializer(Path.class, new KeyDeserializer() {
                @Override
                public Path deserializeKey(String key, DeserializationContext context) {
                    return Path.of(key);
                }
            });
            addDeserializer(Path.class, new FromStringDeserializer<Path>(Path.class) {
                private static final long serialVersionUID = 1L;

                @Override
                protected Path _deserialize(String value, DeserializationContext context) {
                    return Path.of(value);
                }

                @Override
                protected Path _deserializeFromEmptyString(DeserializationContext context) {
                    return Path.of("");
                }
            });
        }

        @Override
        public void setupModule(SetupContext context) {
            super.setupModule(context);
            context.setMixInAnnotations(MavenRepository.class, RepositoryMixin.class);
            context.appendAnnotationIntrospector(new FullConstructorIntrospector());
        }
    }

    /**
     * OpenRewrite marks the widest constructor of MavenRepository as ignored, which would leave no way to read one.
     * Also
     * refuses to write a tree or marker that holds a repository password, so that no password ends up in a cache.
     */
    private abstract static class RepositoryMixin {
        // OpenRewrite never writes the two, which would read back a repository without its credentials.
        @JsonProperty(access = JsonProperty.Access.AUTO)
        private String username;

        @JsonProperty(access = JsonProperty.Access.AUTO)
        @JsonSerialize(using = RefusePassword.class)
        private String password;

        @JsonIgnore(false)
        RepositoryMixin(
                String id,
                String uri,
                String releases,
                String snapshots,
                boolean knownToExist,
                String username,
                String password,
                Duration timeout,
                Boolean deriveMetadataIfMissing) {}
    }

    private static final class RefusePassword extends JsonSerializer<String> {
        @Override
        public void serialize(String value, JsonGenerator generator, SerializerProvider serializers)
                throws IOException {
            throw JsonMappingException.from(generator, "Not writing a repository password to disk");
        }
    }

    /** Offers the constructor taking the most arguments as creator for OpenRewrite classes that declare none. */
    private static final class FullConstructorIntrospector extends NopAnnotationIntrospector {
        private static final long serialVersionUID = 1L;

        @Override
        public JsonCreator.Mode findCreatorAnnotation(MapperConfig<?> config, Annotated annotated) {
            if (!(annotated instanceof AnnotatedConstructor constructor)) {
                return null;
            }
            Class<?> type = constructor.getDeclaringClass();
            if (!type.getName().startsWith("org.openrewrite.")) {
                return null;
            }
            Constructor<?>[] declared = type.getDeclaredConstructors();
            if (Arrays.stream(declared).anyMatch(c -> c.isAnnotationPresent(JsonCreator.class))) {
                return null;
            }
            boolean widest = Arrays.stream(declared)
                    .filter(c -> !c.isSynthetic())
                    .allMatch(c -> c.getParameterCount() <= constructor.getParameterCount());
            return widest && constructor.getParameterCount() > 0 ? JsonCreator.Mode.PROPERTIES : null;
        }
    }
}
