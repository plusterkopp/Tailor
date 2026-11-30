package de.pkmd.tailor;

import de.pkmd.tailor.settings.Settings;
import de.pkmd.tailor.settings.SettingsStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class TailorTest {

    @TempDir
    Path dir;

    /** Starts Tailor, which stops at its window when headless, and prints key names as its menus show them. */
    static final class Start {
        public static void main(String[] args) {
            Tailor.main(args);
            System.out.println(InputEvent.getModifiersExText(InputEvent.CTRL_DOWN_MASK) + "+"
                    + KeyEvent.getKeyText(KeyEvent.VK_COMMA) + ", "
                    + InputEvent.getModifiersExText(InputEvent.SHIFT_DOWN_MASK) + "+" + KeyEvent.getKeyText(KeyEvent.VK_F3));
            System.exit(0);
        }
    }

    /** AWT loads the names of keys once, when it starts, so Tailor has to switch the language before. */
    @Test
    void keyNamesAreInTheChosenLanguageNotTheSystems() throws IOException, InterruptedException {
        Path file = dir.resolve("settings.json");
        Settings s = new Settings().normalize();
        s.language = "en";
        new SettingsStore(file).save(s);
        // in a JVM of its own, on a German system: in this one, AWT started long ago
        Path errors = dir.resolve("errors.txt");
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.language=de", "-Duser.country=DE", "-Djava.awt.headless=true",
                "-cp", System.getProperty("java.class.path"), Start.class.getName(), "--config", file.toString())
                .redirectError(errors.toFile()).start();
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            fail("Tailor did not stop");
        }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals("Ctrl+Comma, Shift+F3", out.strip(), Files.readString(errors));
    }
}
