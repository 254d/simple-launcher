package jp.launcher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.List;

/**
 * Represents a bookmark or a folder containing other bookmarks.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public class Entry {
    /** Type identifier for a folder entry. */
    public static final String FOLDER = "folder";
    /** Type identifier for a web URL entry. */
    public static final String URL = "url";
    /** Type identifier for a local file or directory entry. */
    public static final String FILE = "file";

    /** Entry type; one of {@link #FOLDER}, {@link #URL}, or {@link #FILE}. */
    public String type;
    /** Display name shown for this entry; an empty name is allowed. */
    public String name;
    /** URL or filesystem path to open; {@code null} for folders. */
    public String target;
    /** Base64-encoded favicon image for URL entries. */
    public String faviconBase64;
    /** Child entries for folders; normally empty for non-folder entries. */
    public List<Entry> children = new ArrayList<>();

    /** Creates an empty entry for JSON deserialization. */
    public Entry() {
    }

    /**
     * Creates an entry with the specified type, display name, and target.
     *
     * @param type   entry type, such as {@link #FOLDER}, {@link #URL}, or
     *               {@link #FILE}
     * @param name   display name; may be empty
     * @param target URL or filesystem path, or {@code null} for folders
     */
    public Entry(String type, String name, String target) {
        this.type = type;
        this.name = name;
        this.target = target;
    }

    /**
     * Checks whether this entry represents a folder.
     *
     * @return {@code true} if this entry's type is {@link #FOLDER}
     */
    public boolean isFolder() {
        return FOLDER.equals(type);
    }
}
