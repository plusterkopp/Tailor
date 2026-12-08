package de.pkmd.tailor.settings;

/**
 * A filter the user saved: its query with syntax and options and, if given, a name. The query is
 * what tells saved filters apart; the name is only a label for the list and the menu.
 *
 * @param name  the name, or null for none; blank names become null
 * @param query the query to filter with
 */
public record SavedFilter(String name, QueryEntry query) {

    public SavedFilter {
        name = name == null || name.isBlank() ? null : name.strip();
    }

    /** A saved filter without a name. */
    public SavedFilter(QueryEntry query) {
        this(null, query);
    }

    public SavedFilter withName(String n) {
        return new SavedFilter(n, query);
    }

    public SavedFilter withQuery(QueryEntry q) {
        return new SavedFilter(name, q);
    }

    /** How the menu shows it: its name, else its query's text. */
    public String label() {
        return name != null ? name : query.text();
    }
}
