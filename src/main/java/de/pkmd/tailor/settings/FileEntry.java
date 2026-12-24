package de.pkmd.tailor.settings;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * A file reference in a file set or the saved session, with per-file view options.
 * <p>
 * The file name part of {@link #getPath()} may contain the wildcards {@code *} and {@code ?}
 * (e.g. {@code /var/log/app/app-*.log}); with {@link #isNewestOnly()} only the most recently
 * modified match is opened, which suits date-stamped logs.
 * <p>
 * An entry with {@link #getMerge()} files stands for a merged tab of them, with a name. Its path is
 * that of the first file, so that older versions of Tailor open that file instead. In a merge, a
 * file may have a time stamp pattern and a time shift.
 */
public final class FileEntry {

    private String path;
    private String profile;
    private String charset;
    private boolean newestOnly;
    private TabState state;
    private String name;
    private List<FileEntry> merge;
    private String timeFormat;
    private Long timeShift;

    public FileEntry() {
    }

    public FileEntry(String path) {
        this.path = path;
    }

    public FileEntry(String path, String profile, String charset) {
        this.path = path;
        this.profile = profile;
        this.charset = charset;
    }

    public FileEntry copy() {
        FileEntry e = new FileEntry(path, profile, charset);
        e.newestOnly = newestOnly;
        e.state = state == null ? null : state.copy();
        e.name = name;
        e.merge = merge == null ? null : new ArrayList<>(merge.stream().map(FileEntry::copy).toList());
        e.timeFormat = timeFormat;
        e.timeShift = timeShift;
        return e;
    }

    /** A merged tab of {@code files}, named {@code name}. */
    public static FileEntry merged(String name, List<FileEntry> files) {
        FileEntry e = new FileEntry(files.isEmpty() ? null : files.getFirst().getPath());
        e.name = name;
        e.merge = new ArrayList<>(files);
        return e;
    }

    /** True for a merged tab. */
    public boolean isMerged() {
        return merge != null && !merge.isEmpty();
    }

    /** The files of a merged tab, in their order; null for a file. */
    public List<FileEntry> getMerge() {
        return merge;
    }

    public void setMerge(List<FileEntry> merge) {
        this.merge = merge == null ? null : new ArrayList<>(merge);
        if (isMerged()) {
            path = this.merge.getFirst().getPath();
        }
    }

    /** Name of a merged tab; null for a file. */
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    /** Time stamp pattern of a file in a merge (Java's date letters); null to detect it. */
    public String getTimeFormat() {
        return timeFormat;
    }

    public void setTimeFormat(String timeFormat) {
        this.timeFormat = timeFormat == null || timeFormat.isBlank() ? null : timeFormat;
    }

    /** Seconds added to the times of a file in a merge. */
    public long getTimeShift() {
        return timeShift == null ? 0 : timeShift;
    }

    public void setTimeShift(long seconds) {
        timeShift = seconds == 0 ? null : seconds;
    }

    public boolean isPattern() {
        if (path == null) {
            return false;
        }
        String name = path.substring(nameStart(path, File.separatorChar));
        return name.indexOf('*') >= 0 || name.indexOf('?') >= 0;
    }

    /**
     * Where the file name starts in {@code path}. Found in the text, as Windows allows no wildcards
     * in a {@link Path}.
     */
    static int nameStart(String path, char separator) {
        return Math.max(path.lastIndexOf('/'), path.lastIndexOf(separator)) + 1;
    }

    /** The files this entry stands for. A plain path is returned even if the file does not exist yet. */
    public List<Path> resolve() {
        if (path == null || path.isBlank()) {
            return List.of();
        }
        Path dir;
        PathMatcher matcher;
        try {
            if (!isPattern()) {
                return List.of(Path.of(path));
            }
            int name = nameStart(path, File.separatorChar);
            dir = Path.of(name == 0 ? "." : path.substring(0, name));
            matcher = FileSystems.getDefault().getPathMatcher("glob:" + path.substring(name));
        } catch (InvalidPathException e) {
            return List.of(); // like a wildcard in a folder on Windows
        }
        List<Path> matches = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path f : ds) {
                if (matcher.matches(f.getFileName()) && Files.isRegularFile(f)) {
                    matches.add(f);
                }
            }
        } catch (IOException e) {
            return List.of();
        }
        if (newestOnly) {
            return matches.stream().max(Comparator.comparing(FileEntry::modified)).map(List::of).orElse(List.of());
        }
        matches.sort(Comparator.naturalOrder());
        return matches;
    }

    private static FileTime modified(Path p) {
        try {
            return Files.getLastModifiedTime(p);
        } catch (IOException e) {
            return FileTime.fromMillis(0);
        }
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    /** Highlight profile name; null for the default profile. */
    public String getProfile() {
        return profile;
    }

    public void setProfile(String profile) {
        this.profile = profile;
    }

    /** Charset name; null to auto-detect. */
    public String getCharset() {
        return charset;
    }

    public void setCharset(String charset) {
        this.charset = charset;
    }

    public boolean isNewestOnly() {
        return newestOnly;
    }

    public void setNewestOnly(boolean newestOnly) {
        this.newestOnly = newestOnly;
    }

    /** Remembered view state (follow mode, position, bookmarks); may be null. */
    public TabState getState() {
        return state;
    }

    public void setState(TabState state) {
        this.state = state;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FileEntry e && Objects.equals(path, e.path) && Objects.equals(profile, e.profile)
                && Objects.equals(charset, e.charset) && newestOnly == e.newestOnly && Objects.equals(name, e.name)
                && Objects.equals(merge, e.merge) && Objects.equals(timeFormat, e.timeFormat)
                && getTimeShift() == e.getTimeShift();
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, profile, charset, newestOnly, name, merge, timeFormat, getTimeShift());
    }

    @Override
    public String toString() {
        return isMerged() ? name : path;
    }
}
