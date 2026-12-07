package de.pkmd.tailor.settings;

import de.pkmd.tailor.highlight.Query;

/**
 * A find or filter query as the user entered it, with its syntax and options: an entry of the
 * query history. Only the filter can be inverted; find queries have {@code invert} false.
 */
public record QueryEntry(String text, Query.Mode mode, boolean matchCase, boolean invert) {

    /** Repairs what a settings file may lack: no text, or a syntax this version does not know. */
    public QueryEntry {
        text = text == null ? "" : text;
        mode = mode == null ? Query.Mode.SIMPLE : mode;
    }
}
