package de.pkmd.tailor.ui;

import de.pkmd.tailor.Messages;
import de.pkmd.tailor.highlight.HighlightRule;
import de.pkmd.tailor.highlight.Highlighter;
import de.pkmd.tailor.settings.Settings;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.charset.Charset;
import java.util.List;
import java.util.TreeSet;

import static de.pkmd.tailor.Messages.tr;

/** Preferences: the log view, files and polling, appearance and tabs. */
final class SettingsDialog extends JDialog {

    /** Text for comparing the widths of fonts. */
    private static final String SAMPLE = "The quick brown fox jumps over the lazy dog";

    private final MainFrame owner;
    private final Settings settings;

    private final JComboBox<String> fontFamily = new JComboBox<>();
    private final JCheckBox monospacedOnly = new JCheckBox(tr("settings.monospacedOnly"), true);
    private final JSpinner fontSize = spinner(13, 6, 72);
    private final JSpinner lineGap = spinner(2, 0, 64);
    private final JSpinner wrapGap = spinner(0, 0, 64);
    private final JSpinner tabWidth = spinner(4, 1, 16);
    private final JCheckBox wrap = new JCheckBox(tr("settings.wrap"));
    private final JCheckBox lineNumbers = new JCheckBox(tr("settings.lineNumbers"));
    private final JCheckBox follow = new JCheckBox(tr("settings.follow"));
    private final JSpinner pollInterval = spinner(500, 50, 60_000);
    private final JSpinner maxLine = spinner(1, 1, Settings.MAX_LINE_KIB);
    private final JComboBox<String> maxLineUnit = new JComboBox<>(new String[]{"KiB", "MiB"});
    private final JComboBox<String> charset = new JComboBox<>();
    private final JComboBox<String> theme = new JComboBox<>(Settings.THEMES.toArray(new String[0]));
    private final JComboBox<String> tabPlacement = new JComboBox<>(new String[]{"Top", "Bottom", "Left", "Right"});
    private final JComboBox<String> tabFont = new JComboBox<>();
    private final JCheckBox narrowOnly = new JCheckBox(tr("settings.narrowOnly"));
    private final JSpinner tabFontSize = spinner(12, 6, 72);
    private final JSpinner tabHeight = spinner(32, Settings.MIN_TAB_HEIGHT, Settings.MAX_TAB_HEIGHT);
    private final JComboBox<String> language = new JComboBox<>(languages());
    private final JCheckBox restoreSession = new JCheckBox(tr("settings.restoreSession"));
    private final ColorButton searchColor = new ColorButton(tr("settings.searchHighlight"), false);
    private final ColorButton textFg = new ColorButton(tr("editor.textColor"), true);
    private final ColorButton textBg = new ColorButton(tr("editor.background"), true);
    private final JSlider darkBackground = new JSlider(0, Settings.MAX_DARK_BACKGROUND_LIGHTNESS, 25);
    private final JLabel darkBackgroundValue = new JLabel();
    private final LogView preview;
    private final LogView darkPreview;

    static void show(MainFrame owner, Settings settings) {
        new SettingsDialog(owner, settings).setVisible(true);
    }

    private SettingsDialog(MainFrame owner, Settings settings) {
        super(owner, tr("settings.title"), true);
        this.owner = owner;
        this.settings = settings;
        preview = new LogView(ViewConfig.from(settings));
        preview.setPreferredSize(new Dimension(520, 150));
        preview.setSource(LineSource.of(List.of(
                "2026-11-24 10:15:09,042 ERROR [pool-3] de.pkmd.app.Handler - Request failed while processing order "
                        + "4711 for customer 0815; the remote service answered with status 503 (Service Unavailable)",
                "2026-11-24 10:15:10,500 INFO  [main] Unicode: Ärger 日本語 Δελτα "
                        + "✓ →",
                "\tat de.pkmd.app.Db.query(Db.java:117)",
                "2026-11-24 10:15:11,000 WARN  [pool-1] " + tr("settings.previewSpacing"))), true);
        darkPreview = new LogView(ViewConfig.darkPreview(settings));
        darkPreview.setPreferredSize(new Dimension(520, 64));
        darkPreview.setSource(LineSource.of(List.of(
                "2026-11-24 10:15:07,880 WARN  [pool-2] de.pkmd.app.Db - Slow query took 1830 ms",
                "2026-11-24 10:15:09,042 ERROR [pool-3] de.pkmd.app.Handler - Request failed",
                "2026-11-24 10:15:10,500 INFO  [main] de.pkmd.app.Server - Server started on port 8080")), true);

        JTabbedPane pages = new JTabbedPane();
        pages.addTab(tr("settings.page.view"), viewPage());
        pages.addTab(tr("settings.page.files"), filesPage());
        pages.addTab(tr("settings.page.appearance"), appearancePage());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton ok = new JButton(tr("common.ok"));
        JButton cancel = new JButton(tr("common.cancel"));
        JButton apply = new JButton(tr("common.apply"));
        ok.addActionListener(e -> {
            store();
            dispose();
        });
        cancel.addActionListener(e -> dispose());
        apply.addActionListener(e -> store());
        buttons.add(ok);
        buttons.add(cancel);
        buttons.add(apply);
        getRootPane().setDefaultButton(ok);

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(pages, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        load();
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    private JComponent viewPage() {
        Form f = new Form();
        monospacedOnly.addActionListener(e -> fillFonts((String) fontFamily.getSelectedItem()));
        JPanel fontRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        fontRow.add(fontFamily);
        fontRow.add(new JLabel("  " + tr("settings.size") + " "));
        fontRow.add(fontSize);
        f.row(tr("editor.font"), fontRow);
        f.row("", monospacedOnly);
        f.row(tr("settings.lineGap"), withUnit(lineGap, "px"));
        f.row(tr("settings.wrapGap"), withUnit(wrapGap, "px"));
        f.row(tr("settings.tabWidth"), withUnit(tabWidth, tr("settings.columns")));
        f.row("", wrap);
        f.row("", lineNumbers);
        f.row("", follow);
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(f, BorderLayout.NORTH);
        JPanel prev = new JPanel(new BorderLayout());
        prev.setBorder(BorderFactory.createTitledBorder(tr("editor.preview")));
        prev.add(preview);
        p.add(prev, BorderLayout.CENTER);
        for (JSpinner s : List.of(fontSize, lineGap, wrapGap, tabWidth)) {
            s.addChangeListener(e -> updatePreview());
        }
        fontFamily.addActionListener(e -> updatePreview());
        wrap.addActionListener(e -> updatePreview());
        lineNumbers.addActionListener(e -> updatePreview());
        return p;
    }

    private JComponent filesPage() {
        Form f = new Form();
        f.row(tr("settings.poll"), withUnit(pollInterval, "ms"));
        ((JSpinner.DefaultEditor) maxLine.getEditor()).getTextField().setColumns(7);
        maxLineUnit.setRenderer(new NameRenderer(v -> tr("unit." + v)));
        maxLineUnit.addActionListener(e -> {
            // convert, so that the limit stays about the same
            int v = (Integer) maxLine.getValue();
            ClampedModel m = (ClampedModel) maxLine.getModel();
            if (maxLineInMiB()) {
                m.setRange(1, Settings.MAX_LINE_KIB / 1024);
                m.setValue(Math.max(1, Math.round(v / 1024f)));
            } else {
                m.setRange(1, Settings.MAX_LINE_KIB);
                m.setValue(v * 1024);
            }
        });
        JPanel maxLineRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        maxLineRow.add(maxLine);
        maxLineRow.add(Box.createHorizontalStrut(4));
        maxLineRow.add(maxLineUnit);
        maxLineRow.add(new JLabel("  " + tr("settings.maxLineHint")));
        f.row(tr("settings.maxLine"), maxLineRow);
        charset.setEditable(true);
        for (String cs : List.of("UTF-8", "ISO-8859-1", "ISO-8859-15", "windows-1252", "UTF-16LE", "UTF-16BE")) {
            charset.addItem(cs);
        }
        f.row(tr("settings.charset"), charset);
        f.row("", restoreSession);
        f.row("", new JLabel(tr("settings.pollHint")));
        return wrapNorth(f);
    }

    private JComponent appearancePage() {
        Form f = new Form();
        language.setRenderer(new NameRenderer(v -> v.equals("") ? tr("settings.languageSystem",
                Messages.languageName("")) : Messages.languageName((String) v)));
        f.row(tr("settings.language"), language);
        f.row("", new JLabel(tr("settings.languageHint")));
        theme.setRenderer(new NameRenderer(v -> Themes.displayName((String) v)));
        f.row(tr("settings.theme"), theme);
        f.section(tr("settings.fileTabs"));
        tabPlacement.setRenderer(new NameRenderer(v -> tr("placement." + v)));
        f.row(tr("settings.tabPosition"), tabPlacement);
        tabFont.setRenderer(new NameRenderer(v -> v.equals("") ? tr("settings.tabFontDefault",
                UIManager.getFont("TabbedPane.font").getFamily()) : (String) v));
        narrowOnly.addActionListener(e -> fillTabFonts((String) tabFont.getSelectedItem()));
        JPanel tabFontRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        tabFontRow.add(tabFont);
        tabFontRow.add(new JLabel("  " + tr("settings.size") + " "));
        tabFontRow.add(tabFontSize);
        f.row(tr("editor.font"), tabFontRow);
        f.row("", narrowOnly);
        f.row(tr("settings.tabHeight"), withUnit(tabHeight, "px"));
        f.section(tr("settings.logColors"));
        f.row(tr("editor.textColorLabel"), textFg);
        f.row(tr("editor.backgroundLabel"), textBg);
        f.row(tr("settings.searchHighlightLabel"), searchColor);
        f.row("", new JLabel(tr("settings.colorsHint")));
        JPanel darkRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        darkBackground.setMajorTickSpacing(10);
        darkBackground.setPaintTicks(true);
        darkBackground.addChangeListener(e -> updatePreview());
        darkRow.add(darkBackground);
        darkRow.add(Box.createHorizontalStrut(8));
        darkRow.add(darkBackgroundValue);
        f.row(tr("settings.darkBackground"), darkRow);
        f.row("", new JLabel(tr("settings.darkHint")));
        JPanel prev = new JPanel(new BorderLayout());
        prev.setBorder(BorderFactory.createTitledBorder(tr("settings.darkPreview")));
        prev.add(darkPreview);
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(f, BorderLayout.NORTH);
        p.add(prev, BorderLayout.CENTER);
        return p;
    }

    private void load() {
        fillFonts(ViewConfig.resolveFontFamily(settings.fontFamily));
        fontSize.setValue(settings.fontSize);
        lineGap.setValue(settings.lineGap);
        wrapGap.setValue(settings.wrapGap);
        tabWidth.setValue(settings.tabWidth);
        wrap.setSelected(settings.wrap);
        lineNumbers.setSelected(settings.showLineNumbers);
        follow.setSelected(settings.followTail);
        pollInterval.setValue(settings.pollIntervalMs);
        boolean mib = settings.maxLineKiB >= 1024 && settings.maxLineKiB % 1024 == 0;
        maxLineUnit.setSelectedItem(mib ? "MiB" : "KiB");
        maxLine.setValue(mib ? settings.maxLineKiB / 1024 : settings.maxLineKiB);
        charset.setSelectedItem(settings.defaultCharset);
        theme.setSelectedItem(settings.theme);
        language.setSelectedItem(settings.language == null ? "" : settings.language);
        tabPlacement.setSelectedItem(settings.tabPlacement);
        fillTabFonts(settings.tabFontFamily);
        tabFontSize.setValue(settings.tabFontSize > 0 ? settings.tabFontSize : themeTabFontSize());
        tabHeight.setValue(settings.tabHeight > 0 ? settings.tabHeight : themeTabHeight());
        restoreSession.setSelected(settings.restoreSession);
        searchColor.set(HighlightRule.parseColor(settings.searchHighlight));
        textFg.set(HighlightRule.parseColor(settings.textForeground));
        textBg.set(HighlightRule.parseColor(settings.textBackground));
        darkBackground.setValue(settings.darkBackgroundLightness);
        updatePreview();
    }

    private void writeTo(Settings s) {
        s.fontFamily = (String) fontFamily.getSelectedItem();
        s.fontSize = (Integer) fontSize.getValue();
        s.lineGap = (Integer) lineGap.getValue();
        s.wrapGap = (Integer) wrapGap.getValue();
        s.tabWidth = (Integer) tabWidth.getValue();
        s.wrap = wrap.isSelected();
        s.showLineNumbers = lineNumbers.isSelected();
        s.followTail = follow.isSelected();
        s.pollIntervalMs = (Integer) pollInterval.getValue();
        int maxLineValue = (Integer) maxLine.getValue();
        s.maxLineKiB = maxLineInMiB() ? maxLineValue * 1024 : maxLineValue;
        String cs = String.valueOf(charset.getSelectedItem()).trim();
        s.defaultCharset = Charset.isSupported(cs) ? cs : "UTF-8";
        s.restoreSession = restoreSession.isSelected();
        s.tabPlacement = (String) tabPlacement.getSelectedItem();
        String tabFamily = (String) tabFont.getSelectedItem();
        s.tabFontFamily = tabFamily == null || tabFamily.isEmpty() ? null : tabFamily;
        int tabSize = (Integer) tabFontSize.getValue();
        s.tabFontSize = tabSize == themeTabFontSize() ? 0 : tabSize;
        int height = (Integer) tabHeight.getValue();
        s.tabHeight = height == themeTabHeight() ? 0 : height;
        String lang = (String) language.getSelectedItem();
        s.language = lang == null || lang.isEmpty() ? null : lang;
        s.searchHighlight = HighlightRule.formatColor(searchColor.get());
        s.textForeground = HighlightRule.formatColor(textFg.get());
        s.textBackground = HighlightRule.formatColor(textBg.get());
        s.darkBackgroundLightness = darkBackground.getValue();
    }

    private void store() {
        writeTo(settings);
        String newTheme = (String) theme.getSelectedItem();
        if (!newTheme.equals(settings.theme)) {
            settings.theme = newTheme;
            owner.applyTheme();
        } else {
            owner.applySettings();
        }
        owner.saveSettings();
    }

    private void updatePreview() {
        Settings tmp = new Settings();
        writeTo(tmp);
        tmp.maxLineKiB = Math.max(1, tmp.maxLineKiB);
        tmp.normalize();
        ViewConfig cfg = ViewConfig.from(tmp);
        preview.setConfig(cfg);
        preview.setHighlighter(Highlighter.compile(settings.profile(null), cfg.colors()));
        ViewConfig dark = ViewConfig.darkPreview(tmp);
        darkPreview.setConfig(dark.withLineNumbers(false));
        darkPreview.setHighlighter(Highlighter.compile(settings.profile(null), dark.colors()));
        darkBackgroundValue.setText(darkBackground.getValue() + " %");
    }

    private void fillFonts(String select) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.add(Font.MONOSPACED);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1, 1,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        for (String fam : ViewConfig.installedFamilies()) {
            if (!monospacedOnly.isSelected() || isMonospaced(g, fam)) {
                names.add(fam);
            }
        }
        g.dispose();
        if (select != null) {
            names.add(select);
        }
        fontFamily.removeAllItems();
        for (String n : names) {
            fontFamily.addItem(n);
        }
        fontFamily.setSelectedItem(select);
    }

    /** Fills the list of tab fonts: "" for the theme's, then the installed ones, or only the narrow ones. */
    private void fillTabFonts(String select) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1, 1,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        int themeWidth = g.getFontMetrics(UIManager.getFont("TabbedPane.font").deriveFont(12f)).stringWidth(SAMPLE);
        for (String fam : ViewConfig.installedFamilies()) {
            if (!narrowOnly.isSelected() || isNarrow(g, fam, themeWidth)) {
                names.add(fam);
            }
        }
        g.dispose();
        if (select != null && !select.isEmpty()) {
            names.add(select);
        }
        tabFont.removeAllItems();
        tabFont.addItem("");
        for (String n : names) {
            tabFont.addItem(n);
        }
        tabFont.setSelectedItem(select == null ? "" : select);
    }

    private static int themeTabFontSize() {
        return UIManager.getFont("TabbedPane.font").getSize();
    }

    private static int themeTabHeight() {
        int h = UIManager.getInt("TabbedPane.tabHeight");
        return h > 0 ? h : 32;
    }

    /**
     * True if {@code family} has Latin letters and writes them narrower than the theme's font does,
     * by more than 8 %; {@code themeWidth} is the width of the sample in the theme's font at 12 pt.
     */
    private static boolean isNarrow(java.awt.Graphics2D g, String family, int themeWidth) {
        Font f = new Font(family, Font.PLAIN, 12);
        return f.canDisplayUpTo(SAMPLE) < 0 && g.getFontMetrics(f).stringWidth(SAMPLE) < themeWidth * 0.92;
    }

    private static boolean isMonospaced(java.awt.Graphics2D g, String family) {
        java.awt.FontMetrics fm = g.getFontMetrics(new Font(family, Font.PLAIN, 12));
        return fm.charWidth('i') == fm.charWidth('W') && fm.charWidth('i') > 0 && fm.charWidth('.') == fm.charWidth('m');
    }

    // ------------------------------------------------------------------ helpers

    /** "" for the system's language, then the tags of the languages there are texts for. */
    private static String[] languages() {
        List<String> l = new java.util.ArrayList<>(List.of(""));
        l.addAll(Messages.LANGUAGES);
        return l.toArray(new String[0]);
    }

    private boolean maxLineInMiB() {
        return "MiB".equals(maxLineUnit.getSelectedItem());
    }

    private static JSpinner spinner(int value, int min, int max) {
        JSpinner s = new JSpinner(new ClampedModel(value, min, max));
        ((JSpinner.DefaultEditor) s.getEditor()).getTextField().setColumns(5);
        return s;
    }

    /**
     * Integer spinner model that clamps values outside its range instead of rejecting them, so that
     * typing a too large number gives the maximum rather than silently keeping the old value.
     */
    private static final class ClampedModel extends SpinnerNumberModel {
        private int min;
        private int max;

        ClampedModel(int value, int min, int max) {
            super(Integer.valueOf(value), null, null, Integer.valueOf(1));
            this.min = min;
            this.max = max;
        }

        void setRange(int min, int max) {
            this.min = min;
            this.max = max;
            setValue(getValue());
        }

        @Override
        public void setValue(Object value) {
            if (value instanceof Number n) {
                int clamped = (int) Math.max(min, Math.min(max, n.longValue()));
                boolean changed = clamped != n.longValue();
                super.setValue(clamped);
                if (changed) {
                    fireStateChanged(); // the editor still shows the rejected text otherwise
                }
            } else {
                super.setValue(value);
            }
        }
    }

    private static JComponent withUnit(JComponent c, String unit) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        p.add(c);
        p.add(new JLabel("  " + unit));
        return p;
    }

    private static JComponent wrapNorth(JComponent c) {
        JPanel p = new JPanel(new BorderLayout());
        p.add(c, BorderLayout.NORTH);
        return p;
    }

    private static final class Form extends JPanel {
        private int y;

        Form() {
            super(new GridBagLayout());
            setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        }

        /** A heading over the rows that follow, with a line beside it. */
        void section(String title) {
            JLabel l = new JLabel(title);
            l.setFont(l.getFont().deriveFont(Font.BOLD));
            GridBagConstraints h = new GridBagConstraints();
            h.gridx = 0;
            h.gridy = y;
            h.anchor = GridBagConstraints.LINE_START;
            h.insets = new Insets(14, 0, 4, 10);
            add(l, h);
            GridBagConstraints line = new GridBagConstraints();
            line.gridx = 1;
            line.gridy = y++;
            line.fill = GridBagConstraints.HORIZONTAL;
            line.insets = new Insets(14, 0, 4, 0);
            add(new JSeparator(), line);
        }

        void row(String label, JComponent c) {
            GridBagConstraints l = new GridBagConstraints();
            l.gridx = 0;
            l.gridy = y;
            l.anchor = GridBagConstraints.LINE_END;
            l.insets = new Insets(4, 0, 4, 10);
            add(new JLabel(label), l);
            GridBagConstraints f = new GridBagConstraints();
            f.gridx = 1;
            f.gridy = y++;
            f.weightx = 1;
            f.anchor = GridBagConstraints.LINE_START;
            f.insets = new Insets(4, 0, 4, 0);
            add(c, f);
        }
    }

    /** Color picker button; optional colors get a "Default" button to clear them. */
    private static final class ColorButton extends JPanel {
        private final JButton button = new JButton();
        private Color color;

        ColorButton(String title, boolean optional) {
            super(new FlowLayout(FlowLayout.LEFT, 0, 0));
            add(button);
            button.addActionListener(e -> {
                Color c = JColorChooser.showDialog(this, title, color != null ? color : Color.WHITE);
                if (c != null) {
                    set(new Color(c.getRGB()));
                }
            });
            if (optional) {
                JButton reset = new JButton(tr("common.default"));
                reset.addActionListener(e -> set(null));
                add(javax.swing.Box.createHorizontalStrut(6));
                add(reset);
            }
        }

        void set(Color c) {
            color = c;
            button.setIcon(Icons.swatch(c, 28, 14));
            button.setText(c == null ? tr("settings.themeDefault") : HighlightRule.formatColor(c));
        }

        Color get() {
            return color;
        }
    }
}
