# Changelog

Each section becomes the notes of the GitHub release of its version, so a line break in it is a
line break there too.

## 0.2.0 – not released yet

- Releases include `tailor.ico`, Tailor's icon for Windows shortcuts to the jar.
- Menus and tooltips show shortcuts in the language chosen in Settings: Ctrl+F, not Strg+F, in English on a German system.
- The default profile highlights XML in log messages: tags in purple and end tags faded, so that the values stand out, also in XML written without spaces. Existing settings get the two rules on top of their default profile.
- To fit more tabs, Settings › Appearance has a *File tabs* group with the tabs' position, a font for their titles, e.g. a condensed one (*Narrow fonts only* lists them), and the tabs' height. The *View* page is now called *Log View*.
- The rule editor's pattern field wraps long patterns onto up to four lines, so that they can be seen whole, and the rules list shows a pattern that is cut off as tooltip.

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
