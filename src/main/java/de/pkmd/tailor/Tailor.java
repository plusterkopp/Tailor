package de.pkmd.tailor;

import de.pkmd.tailor.settings.FileSet;
import de.pkmd.tailor.settings.Settings;
import de.pkmd.tailor.settings.SettingsStore;
import de.pkmd.tailor.ui.MainFrame;
import de.pkmd.tailor.ui.Themes;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static de.pkmd.tailor.Messages.tr;

/** Entry point: {@code tailor [--config FILE] [--fileset NAME] [FILE...]}. */
public final class Tailor {

    private Tailor() {
    }

    /** Tailor's version, from the jar's manifest; "dev" when running from the build directory. */
    public static String version() {
        String v = Tailor.class.getPackage().getImplementationVersion();
        return v != null ? v : "dev";
    }

    public static void main(String[] args) {
        List<Path> files = new ArrayList<>();
        String fileSet = null;
        String config = null;
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "-h", "--help" -> {
                    System.out.print(tr("cli.usage"));
                    return;
                }
                case "-s", "--fileset" -> fileSet = value(args, ++i, a);
                case "-c", "--config" -> config = value(args, ++i, a);
                default -> {
                    if (a.startsWith("-") && a.length() > 1) {
                        System.err.println(tr("cli.unknownOption", a) + "\n\n" + tr("cli.usage"));
                        System.exit(2);
                    }
                    files.add(Path.of(a));
                }
            }
        }
        System.setProperty("apple.laf.useScreenMenuBar", "true");
        System.setProperty("apple.awt.application.name", "Tailor");
        SettingsStore store = config != null ? new SettingsStore(Path.of(config)) : SettingsStore.forUser();
        // The language before anything of AWT: it loads the names of keys in menus and tooltips, like
        // Ctrl and Shift, only once, in the language that is the default then
        Settings settings = store.load();
        Messages.setLanguage(settings.language);
        settings.addNewDefaultRules();
        String set = fileSet;
        SwingUtilities.invokeLater(() -> start(store, settings, files, set));
    }

    private static void start(SettingsStore store, Settings settings, List<Path> files, String fileSet) {
        Messages.swingTexts().forEach(UIManager::put);
        Themes.apply(settings.theme);
        MainFrame frame = new MainFrame(store, settings);
        frame.setVisible(true);
        if (files.isEmpty() && fileSet == null) {
            frame.restoreSession();
            return;
        }
        if (fileSet != null) {
            Optional<FileSet> s = settings.fileSets.stream().filter(f -> f.getName().equals(fileSet)).findFirst();
            if (s.isPresent()) {
                frame.openFileSet(s.get());
            } else {
                JOptionPane.showMessageDialog(frame, tr("cli.noFileSet", fileSet), "Tailor",
                        JOptionPane.WARNING_MESSAGE);
            }
        }
        frame.openPaths(files);
    }

    private static String value(String[] args, int i, String option) {
        if (i >= args.length) {
            System.err.println(tr("cli.needsValue", option) + "\n\n" + tr("cli.usage"));
            System.exit(2);
        }
        return args[i];
    }
}
