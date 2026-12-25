# Changelog

Each section becomes the notes of the GitHub release of its version and of its release
candidates, so a line break in it is a line break there too.

## 0.4.1 – 2026-12-25

Tailor 0.4.1 needs far less CPU and memory while many logs grow: with word wrap on and 31 busy logs on Windows, about a third of the CPU time of 0.4.0. As 0.4.0 was published only as a release candidate, this is also the first release with merged logs, described in the [notes of 0.4.0](https://github.com/plusterkopp/Tailor/releases/tag/v0.4.0-rc2). To update, replace the jar; your settings are kept.

- **Less CPU and memory with many growing files:** with word wrap on, tabs that are not selected no longer lay out the end of their log each time it grows, only when you switch to them, and a tab that does not follow its log no longer lays out the end at all. Until now, each of them also kept up to 4,000 laid out lines in memory, several GB with 28 busy logs.
- **`--config` with a file name alone**, without a folder, works: until now, Tailor could not save its settings then, and its window did not close.
- **Rotated logs on Windows:** Tailor notices that a log was replaced or rewritten also when the new one is already as long as the old one was. Until now, it showed garbled or empty lines then; on other systems, only for logs rewritten in place.
- **File sets with wildcards on Windows:** `*` and `?` in the file name, like `app-*.log`, work there too; until now they caused an error.

## 0.4.0 – 2026-12-08

Tailor 0.4.0 merges logs: check the tabs you want and get one tab with their lines sorted by time stamp, each line showing by a muted color which file it comes from. To update, replace the jar; your settings are kept.

- **Merged logs:** *Merge Tabs…* in the right-click menu of a tab (also File › Merge Tabs…, Ctrl+Shift+M) merges the files you check into one tab, sorted by their time stamps; lines without one, like stack traces, stay with the line above. Each line shows the file it comes from by a muted color behind its time stamp and a stripe at the edge of the gutter: the tab's tooltip lists the files with their colors, the status bar shows the file and line number of the current line, and *Show in …* in the right-click menu opens the file at that line. Tailor detects the common time stamp formats (ISO 8601, yyyy/MM/dd, dd.MM.yyyy, log4j, syslog, Apache); for others, enter a pattern with Java date letters, and a shift per file corrects a clock that is off. Lines that arrive late are sorted into place while the view stays where it is; filter, find, bookmarks, go to line, copy and follow work as in other tabs. A merged tab does not depend on the tabs it was made from, is restored on the next start, and can be edited (*Edit Merge…*) or saved as a file set. File sets can open their files as one merged tab (*Open as one merged tab* in the file set dialog).

## 0.3.0 – 2026-12-08

Tailor 0.3.0 lets you save the filters you want to keep and use them with Alt+1 … Alt+9, and a right click into a log view opens a menu to copy, find or filter the selection. To update, replace the jar; your settings are kept, and the filter history of 0.2.1 becomes your saved filters.

- **Saved filters:** you decide which filters to keep: ☆ next to the filter, Ctrl+S or Filters › Save Filter saves the filter in use, with its syntax (Text, Simple, Regex) and options (match case, invert). Nothing is saved on its own any more, so the list at the filter field holds only what you chose to keep. It shows each filter with its name, if you gave it one, and its syntax and options; picking one restores it exactly. Saved filters apply to every file, and the filter in use stays when you switch tabs, as before. A right click on a filter in the list, or a click on the filled ★ of the one in use, uses, renames or removes it; Delete removes the one marked in the open list. The new Filters menu lists them, the first nine with Alt+1 … Alt+9, and Filters › Manage Saved Filters… names, edits, orders and deletes them, several at once too. *Filter by Selection* in the right-click menu of the log views filters for the selected text. ↓ moves in the open list, and opening it no longer scans the file again. Settings export and import take the saved filters along. The filters earlier versions kept (those confirmed with Enter) become saved filters, so that none is lost; remove the ones you do not need in the dialog.
- **Find history:** find remembers every query you use, not only those confirmed with Enter or F3: also when you open the list, move on to the log, close the bar, or quit Tailor. Each query keeps its syntax and match case, which the list shows next to it, and picking it restores the query exactly; the same text with other options is a query of its own. The list is as wide as its queries need and keeps 100 of them instead of 30. The history of earlier versions is kept, with the syntax and match case selected last.
- **Switching the theme** in the settings no longer stops the find and filter fields: until now, they reacted to typing again only after a restart. The filter pane takes the new theme over also when it is hidden at the time; until now it kept the colors of the old one, as did its results for the other tabs.
- **Copying log lines:** a right click into a log view, the filter pane included, opens a menu to copy the selection or the clicked line, or the selected lines whole (also Ctrl+Shift+C), and to find the selection, make a rule from it or set or remove a bookmark. Shift with ↑/↓, Page Up/Down or Home/End selects whole lines, Shift+click selects from the current line on. As before, Ctrl+C copies the selection, or the current line if nothing is selected.

## 0.2.1 – 2026-12-01

Tailor 0.2.1 fixes the list of narrow fonts for tab titles and makes the explanations in the dialogs easy to read. To update, replace the jar; your settings are kept.

- **Narrow fonts:** *Narrow fonts only* (Settings › Appearance) lists the narrow typefaces in all their weights. 0.2.0 compared each font with the theme's font at the same size, which measured the size of the letters and the weight more than the width: on Windows it let script fonts through and kept only the light cuts of condensed typefaces.
- **Font lists:** fonts that Java would show in its default font instead are left out, like some that Windows lists for its variable fonts.
- **Readable explanations:** the explanations below settings and in the color dialog are as large as the other texts, not a third smaller. All explanations, also in the rule editor and the file sets, wrap to the width of their dialog and have a gray with enough contrast to read them easily.

## 0.2.0 – 2026-12-01

Tailor 0.2.0 makes XML in log messages easier to read and fits more tabs. Like 0.1.0, `tailor-0.2.0.jar` runs on Java 21 or newer. To update, replace the jar; your settings are kept.

- **XML in log messages:** the default profile colors XML tags purple and end tags a faded purple, so that the values between them stand out, also in XML written without spaces. Generics like `List<String>` and `<init>` in stack frames are left alone. Your default profile gets the two rules on top when 0.2.0 first starts; you can change or delete them in the rule editor, and deleted ones stay deleted.
- **More tabs at a glance:** Settings › Appearance has a *File tabs* group with the tabs' position, a font for their titles, e.g. a condensed one (*Narrow fonts only* lists them), and the tabs' height. With the defaults, tabs look as before.
- **Long patterns:** the rule editor's pattern field wraps long patterns onto up to four lines, so that they can be seen whole, and the rules list shows a pattern that is cut off as tooltip.
- **Shortcuts in your language:** menus and tooltips name keys in the language chosen in Settings: Ctrl+F, not Strg+F, with English on a German system.
- **Settings pages:** *View* is now called *Log View*, and the log colors on *Appearance* have a heading of their own.
- **Windows icon:** releases include `tailor.ico` for shortcuts to the jar, which has no icon of its own (shortcut Properties › Change Icon…).

## 0.1.0 – 2026-11-30

The first release of Tailor, a cross-platform live log viewer in the spirit of BareTail. `tailor-0.1.0.jar` runs on Java 21 or newer:

```
java -jar tailor-0.1.0.jar [--fileset NAME] [--config FILE] [file...]
```

- Follows files live by polling, also on network shares and through truncation and rotation, and never locks them.
- Handles large files (tested with 5 GB) and long lines (tested with 40 MB).
- Highlights with regex or literal rules in profiles, whole lines or just the matched text, over the whole line however long it is. Rule colors adapt to light and dark themes.
- Filter pane, find with highlight-all, bookmarks, go to line, jump to the next line colored by a rule.
- Tabs on any side, file sets, the last session restored on start, settings export and import.
- In English, German, French and Thai.

The [README](https://github.com/plusterkopp/Tailor#readme) describes all features and the keyboard shortcuts.
