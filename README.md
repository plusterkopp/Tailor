# Tailor

A cross-platform live log viewer in the spirit of [BareTail](https://baremetalsoft.com/baretail/):
Java 21, Swing + FlatLaf, no native code.

## Features

- **Live following** by file system polling (works the same on every OS and on network shares).
  Growth is indexed incrementally; truncation and rotation (rename + recreate, copytruncate) are
  detected and the file is re-read. Files are never locked: polls open them briefly, reads share a
  handle that is closed after 1.5 s idle.
- **Large files** (tested with 5 GB): a sparse line index (one offset per 64 lines, ~6 MB for
  50 M lines) lets you jump anywhere instantly. Lines longer than 256 KB are recorded in the index and
  skipped by seeking.
- **Long lines** (tested with 40 MB): only the visible part of a line is laid out, so a 30 MB line
  scrolls like any other. Wrapped, you page and scroll through its rows (the scrollbar moves within
  it too); unwrapped, Ctrl+→ goes to its end. Find jumps to matches inside it. Lines longer than the
  maximum line length (default 1 MiB, up to 1 GiB) are shown truncated, with a marker.
- **Highlighting** with regex or literal rules in named profiles. Each attribute (text color, background,
  bold, italic, underline, strikethrough) is optional and inherited from the layer below:
  view defaults → line rules (whole line) → match rules (matched text). So a line rule can color
  error lines while a match rule makes just the keyword bold. Rule editor with live preview. The
  default profile colors levels, exceptions, timestamps and stack frames, and XML in messages: tags
  in a color of their own and end tags faded, so that the values stand out, also in XML without spaces.
  Rules apply to the whole line however long it is. On lines over 16 K characters, they are matched
  in the background, one rule per core at a time: the line shows right away, highlighted as far as
  the rules can tell from around what is visible, and gets the full highlighting when the scans are
  done (40 rules on a 32 MB line: under a second). The scans stop as soon as the line is scrolled
  out of sight and pick up where they were when it comes back.
- **Highlight colors follow light and dark.** Each color remembers whether it was chosen on a light
  or a dark background. On the other kind it keeps its OKLCH hue and gets the lightness at which it
  stands out from the background as much as where it was chosen (WCAG contrast, at least 4.5:1 for
  text): dark red text on white becomes light red text on dark, a pale band a dim one. How dark the
  dark background gets is a setting (OKLCH lightness, default 25 %). The color dialog has an OKLCH
  section (lightness, chroma and hue on gradient bars, hatched where screens cannot show the color)
  and shows the color on the current background next to its adapted version on the other kind,
  with the text contrast of both.
- **Filter pane** below the tabs: only lines matching a query (or, inverted, not matching), with their
  original line numbers; keeps up as the file grows; clicking a line moves the main view there.
  The query belongs to the window and stays as it is when switching tabs; each tab keeps its own
  results, so switching back and forth only scans lines that are new.
- **Saved filters**: ☆ next to the filter (or Ctrl+S) saves the filter in use, with its syntax and
  options; nothing is saved on its own, so the list holds only what you chose to keep. Saved
  filters apply to every file. The list at the filter field (its arrow, or Alt+↓) shows them with
  their names, and picking one restores it exactly; the Filters menu and Alt+1 … Alt+9 use them
  too. A right click on one in the list, or a click on the filled ★, uses, renames or removes it;
  Filters › Manage Saved Filters… names, edits, orders and deletes them. *Filter by Selection* in
  the right-click menu of the log views filters for the selected text.
- **Find** with next/previous, wrap-around and highlight-all. Like the filter, the find query belongs
  to the window and stays as it is when switching tabs; highlight-all marks matches in every tab.
  **Jump to next line colored by a line rule** (Alt+↓/↑); bookmarks; go to line.
- **Copying**: Ctrl+C copies the selection, or the current line if nothing is selected; Ctrl+Shift+C
  copies the selected lines whole. Shift with ↑ / ↓, PgUp / PgDn or Home / End selects whole lines.
  The right-click menu (also Shift+F10) has both, and find, filter by the selection, a new rule from
  it and the bookmark; in the filter pane it copies matching lines.
- Query syntax for find and filter, selectable per query:
  - **Text**: the literal text
  - **Simple** (for humans): `timeout order` both words, any order · `error | warn` either ·
    `-heartbeat` exclude · `"user 42"` phrase · `conn*refused` wildcard
  - **Regex**: full `java.util.regex`
- **Find history**: find keeps the last 100 queries used, with their syntax and match case; the
  list at the find field (its arrow, or Alt+↓) shows them next to each query, and picking one
  restores the query exactly. A query counts as used when you press Enter or F3, open the list,
  move on from the bar, e.g. into the log, close the bar or quit Tailor.
- **Fonts and Unicode**: any installed font; characters missing in it fall back to a font that has
  them (CJK, Greek, symbols). Tabs expanded, control characters made visible. UTF-8, UTF-16 (BOM or
  heuristic), any Java charset per file. NUL-preallocated files (IIS) are handled.
- **Spacing**: space between log lines and space between the rows of a wrapped line are separate
  settings.
- **Tabs** for multiple files (closable, middle-click, change indicator, top/bottom/left/right). On the
  left or right, titles are left-aligned and the strip can be dragged narrower than its longest title
  (double-click its edge to fit it again); shortened titles show in full as tooltip. To fit more
  tabs, their titles can have a font of their own, e.g. a condensed one (Settings › Appearance lists
  the narrow fonts on request), and the tabs can be lower.
- **File sets**: named groups of files (with wildcards, optionally only the newest match), per-file
  highlight profile and encoding; open with one click or `--fileset NAME`, a tab per file or all of
  them as one merged tab.
- **Merged logs**: *Merge Tabs…* in the right-click menu of a tab (also File › Merge Tabs…,
  Ctrl+Shift+M) merges the files you check into one tab, sorted by their time stamps. Lines without
  one, like stack traces, stay with the line above; lines before the first time stamp of a file come
  first; lines with the same time keep the order of the files in the dialog. The time stamp formats
  are detected: ISO 8601 (`T` or space, `,` or `.` before the fraction, offsets), `yyyy/MM/dd`,
  `dd.MM.yyyy`, log4j's `dd MMM yyyy`, syslog's `MMM d` (with the year from the file date) and
  Apache's `[dd/MMM/yyyy:HH:mm:ss Z]`; for others, enter a pattern with Java date letters. Times
  without an offset are local time, and a shift per file corrects a clock that is off. Each line
  shows the file it comes from by a muted color behind its time stamp and a stripe at the edge of
  the gutter; the tab's tooltip lists the colors, the status bar shows the file and line number of
  the current line, and *Show in …* in the right-click menu opens the file at that line. Lines that
  arrive late are sorted into place while the view stays where it is; filter, find, bookmarks, go
  to line, copy and follow work as in any tab. A merged tab does not depend on the tabs it was made
  from, is restored on the next start and can be edited (*Edit Merge…*) or saved as a file set. It
  needs about one byte per line on top of the files' own indexes.
- **State**: open files with their follow mode, position and bookmarks, the filter and find
  queries, the find history and window geometry are restored on the next start (autosaved every
  30 s). Settings export/import (selectively: profiles, file sets, saved filters, general settings,
  find history).
- **Languages**: English, German, French and Thai, following the system or the choice in Settings ›
  Appearance (after a restart). Java's own dialogs, the names of keys in menus and number formats
  follow too; for Thai, which Java has no texts for, Tailor brings the texts of the option, color
  and file dialogs itself.
- Drag and drop of files onto the window; light and dark themes. The toolbar icons are drawn in
  code (no image files, sharp at any scale): open, file sets, wrap, find and filter in the theme's
  icon colors, follow and highlight rules in their own colors in every theme.

## Download and run

Tailor needs Java 21 or newer. Download `tailor-<version>.jar` from
[Releases](https://github.com/plusterkopp/Tailor/releases) and start it with

```
java -jar tailor-<version>.jar [--fileset NAME] [--config FILE] [file...]
```

Without arguments the last session is reopened. A jar has no icon of its own; on Windows, a
shortcut to it gets Tailor's icon from `tailor.ico`, which each release includes (shortcut
Properties › Change Icon…).

Settings live in `~/.config/tailor/settings.json` (Linux), `~/Library/Application Support/Tailor`
(macOS) or `%APPDATA%\Tailor` (Windows); `--config FILE` uses another file (e.g. portable use).

## Build

`mvn package` builds the same runnable jar as `target/tailor-<version>-all.jar`, and the icon as
`target/tailor.ico`. In IntelliJ IDEA open the folder as a Maven project and use the shared run
configuration *Tailor*.

Tests: `mvn test`; the 5 GB sparse-file test runs with `mvn test -Dtailor.largeTests=true`.

To release a version: set it in `pom.xml` without `-SNAPSHOT`, describe it in a
`## <version> – <date>` section of `CHANGELOG.md`, commit and push. Test the jar of that commit,
then tag the commit `v<version>` and push the tag on its own (in IntelliJ IDEA: Git › New Tag, then
in the branches popup: Tags › the tag › Push to origin; otherwise leave *Push tags* unchecked). The
*Release* workflow builds and tests the jar and publishes it with `tailor.ico` as a GitHub release,
with that section as notes. To test on other machines first, tag the commit `v<version>-rc1` (rc2
and so on for later candidates): that publishes a pre-release with `tailor-<version>-rc1.jar`.
Once released, a tag stays where it is; fixes go into the next version.

## Keyboard

| Key | Action |
|---|---|
| ↑ / ↓, Ctrl+↑ / Ctrl+↓ | move current line / scroll one row |
| PgUp / PgDn, Home / End | page / start, end of file (End starts following) |
| ← / →, Shift+wheel, Ctrl+← / Ctrl+→ | scroll horizontally, to the start / end of the line (no wrap) |
| Ctrl+F, F3 / Shift+F3 | find, next / previous |
| Ctrl+Shift+F | filter pane |
| Alt+↓ in the find or filter field | find history, saved filters |
| Ctrl+S, Alt+1 … Alt+9 | save the filter in use, use a saved filter |
| Delete in the open list of saved filters | remove the marked one |
| drag, double / triple click, Shift+click | select text, word, line; extend the selection |
| Shift+↑ / ↓, Shift+PgUp / PgDn, Shift+Home / End | select whole lines |
| Ctrl+C, Ctrl+Shift+C | copy the selection (or the current line), the selected lines whole |
| right click, Shift+F10 | menu: copy, find, filter, new rule from the selection, bookmark |
| Alt+↓ / Alt+↑ | next / previous line colored by a line rule |
| Ctrl+G | go to line |
| Ctrl+F2, F2 / Shift+F2, click on gutter | toggle bookmark, next / previous |
| Ctrl+T, Alt+Z, Ctrl+Shift+L | follow tail, word wrap, line numbers |
| Ctrl+= / Ctrl+- / Ctrl+0, Ctrl+wheel | zoom |
| Ctrl+O, Ctrl+W, Ctrl+PgDn / PgUp, F5 | open, close tab, switch tab, reload |
| Ctrl+Shift+M | merge tabs by time stamp |

## Design notes

- `io.LineIndexer` scans 1 MB chunks with SWAR (8 bytes per step) for LF; ~2 GB/s from page cache.
- `io.LogFile` publishes immutable `LineIndex` snapshots; readers pass a snapshot so line counts and
  contents stay consistent while the file grows. Decoded 64-line blocks are cached (LRU, by size).
- `ui.LogView` is a virtual view: the scroll position is (line, wrapped row), only visible lines are
  read, highlighted and laid out (`java.awt.font.TextLayout`), layouts are cached.
- Lines over 2048 characters (`ui.LongLineLayout`) are not laid out as a whole: laying out text costs
  ~0.5 µs per character, wrapping it more (a 4 M character line took 14 s). Instead the line is
  measured with cached glyph advances to find its row breaks (after whitespace, else between
  characters); rows, or 256-character pieces of an unwrapped line, are laid out when painted, and
  match rules run on 16 K chunks as needed. For a 32 MB line: ~200 ms to read and measure it, then
  10–50 ms per page; raising the limit with such lines open takes ~0.2 s.
- Highlighting long lines exactly (`highlight.LongLineHighlight`, `highlight.MatchScan`): a background
  scan per rule goes through the line as `Matcher.find()` does from its start and keeps, per 16 K
  chunk, the match covering the chunk start and the count and a hash of the matches starting in it.
  Painting a chunk then searches only from the end of that match to the start of the one covering
  the next chunk, which gives the same matches as a search from the start of the line; the count and
  hash catch the rare patterns where the limit makes a difference (possessive or atomic parts), and
  the chunk is searched again without it. Until a scan is done, its rule is applied from a search
  around the chunk (line rules: from the first 64 K characters). Scans run on a pool of cores − 1
  threads and only while their line is painted; they stop by the text they read throwing, checked
  every 64 K positions (2 % slower than a plain string). Case-insensitive literals, which most
  rules are, are searched for case-folded in the case-folded text, so that Java uses Boyer-Moore:
  20–40 ms instead of 120–150 ms per 32 MB. With 40 rules (30 literals, 5 regexes, 5 line rules)
  a 32 MB line is complete after 0.8 s on 15 threads, 2.6 s of CPU in all.
- Texts are in `src/main/resources/de/pkmd/tailor/messages*.properties` (UTF-8), looked up with
  `Messages.tr` (`trn` for counts: French counts 0 as one). Texts with arguments are `String.format`
  patterns. `MessagesTest` checks that every language has every key with the same placeholders, and
  that every key the code uses exists. Another language is another `messages_xx.properties` and an
  entry in `Messages.LANGUAGES`; `swing.*` entries in it (only Thai has them) are put into the
  `UIManager` for Java's own dialogs.
- Adapting colors (`highlight.Oklch`, `highlight.ColorAdapter`): a color chosen on light (white)
  shown on dark, or the other way round, is solved for the OKLCH lightness at which its WCAG
  contrast to the new background equals the old one, on the other side of the background, by
  bisection. Text keeps its chroma relative to the most sRGB has at the new lightness (vivid stays
  vivid, and comes back as vivid); backgrounds keep their chroma (pale stays muted). Colors outside
  sRGB lose chroma, not lightness or hue. Highlighters are compiled with the adapted colors when the
  theme or settings change, so painting costs nothing extra.
- Measured on a 1 GB / 10 M line log (page cache hot): fetching the 60 visible lines at a random
  position 0.04 ms, a full 1400×900 frame after a random jump 2.8 ms median, wheel scrolling 0.7 ms
  per frame, filter scan 2.9 s/GB. I/O is ~1.5 % of a frame, so memory mapping would not help
  scrolling; it would also block rotation on Windows and crash (SIGBUS) on truncation.
