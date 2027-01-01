package io.github.atunkodev.core.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.reqstool.annotations.Requirements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

public class RunConfigService {

    private final ObjectMapper yamlMapper = YamlMappers.configMapper();

    @Requirements({"atunko:CORE_0007"})
    public void save(RunConfig config, Path file) throws IOException {
        yamlMapper.writeValue(file.toFile(), config);
    }

    /**
     * Whether a configuration can be saved under {@code name}. A name with a directory separator would put the file
     * outside the directory that configurations are loaded from.
     */
    @Requirements({"atunko:CORE_0007.2"})
    public static boolean isValidName(String name) {
        return !name.isBlank() && name.indexOf('/') < 0 && name.indexOf('\\') < 0;
    }

    /** The run configurations in {@code dir}, sorted; empty when there is no such directory. */
    public List<Path> list(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(RunConfigService::isYaml).sorted().toList();
        }
    }

    private static boolean isYaml(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".yml") || name.endsWith(".yaml");
    }

    @Requirements({"atunko:CORE_0008"})
    public RunConfig load(Path file) throws IOException {
        return yamlMapper.readValue(file.toFile(), RunConfig.class);
    }
}
