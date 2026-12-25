package jp.launcher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Stores launcher bookmarks, appearance preferences, and window geometry as
 * JSON.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Config {
    /** Default per-user location used to load and save launcher settings. */
    public static final Path DEFAULT_PATH = Paths.get(System.getProperty("user.home"), ".simple-launcher",
            "config.json");
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** Configuration schema version. */
    public int version = 1;
    /** Top-level bookmark and folder entries. */
    public List<Entry> items = new ArrayList<>();
    /** Appearance preference: {@code system}, {@code light}, or {@code dark}. */
    public String theme = "system";
    /** Layout orientation: {@code horizontal} or {@code vertical}. */
    public String orientation = "horizontal";
    /** Whether the launcher window stays above other windows. */
    public boolean alwaysOnTop = true;
    /**
     * Saved horizontal position of the launcher window, or {@code null} if unset.
     */
    public Double windowX;
    /** Saved vertical position of the launcher window, or {@code null} if unset. */
    public Double windowY;
    /** Saved outer window width, or {@code null} if unset. */
    public Double windowWidth;
    /** Saved outer window height, or {@code null} if unset. */
    public Double windowHeight;

    /** Creates a configuration with default values. */
    public Config() {
    }

    /**
     * Loads configuration from a JSON file.
     *
     * <p>
     * If the file does not exist, a new configuration with default values is
     * returned.
     * </p>
     *
     * @param p path of the JSON file to read
     * @return the loaded configuration
     * @throws IOException if the file cannot be read or contains invalid JSON
     */
    public static Config load(Path p) throws IOException {
        if (!Files.exists(p))
            return new Config();
        Config c = MAPPER.readValue(p.toFile(), Config.class);
        if (c.items == null)
            c.items = new ArrayList<>();
        return c;
    }

    /**
     * Writes this configuration to a JSON file, creating its parent directory if
     * necessary.
     *
     * @param p destination path
     * @throws IOException if the destination cannot be written
     */
    public void save(Path p) throws IOException {
        if (p.getParent() != null)
            Files.createDirectories(p.getParent());
        MAPPER.writeValue(p.toFile(), this);
    }
}
