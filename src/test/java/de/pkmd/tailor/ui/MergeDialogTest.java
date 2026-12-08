package de.pkmd.tailor.ui;

import de.pkmd.tailor.io.LogFile;
import de.pkmd.tailor.settings.FileEntry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.pkmd.tailor.Messages.tr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MergeDialogTest {

    @TempDir
    Path dir;

    private final List<LogFile> files = new ArrayList<>();

    private static final Map<String, List<String>> SAMPLES = Map.of(
            "app.log", List.of("starting", "2026-12-08 14:03:11,123 INFO up", "2026-12-08 14:03:12,000 INFO ok"),
            "db.log", List.of("08.12.2026 14:03:11 connected"),
            "odd.log", List.of("id=7 t=20261208-140311 x"),
            "plain.log", List.of("no", "times", "here"));

    @BeforeAll
    static void theme() {
        Themes.apply("Light");
    }

    @BeforeEach
    void open() throws IOException {
        for (String name : List.of("app.log", "db.log", "odd.log", "plain.log")) {
            files.add(new LogFile(dir.resolve(name)));
        }
    }

    @AfterEach
    void close() throws IOException {
        for (LogFile f : files) {
            f.close();
        }
    }

    private MergeDialog.Editor editor(boolean... checked) {
        List<MergeDialog.Candidate> c = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            c.add(new MergeDialog.Candidate(files.get(i), i < checked.length && checked[i], null, 0));
        }
        return new MergeDialog.Editor(c, null, f -> SAMPLES.get(f.path().getFileName().toString()), Color.WHITE);
    }

    @Test
    void shifts() {
        assertEquals(0L, MergeDialog.parseShift(""));
        assertEquals(0L, MergeDialog.parseShift(null));
        assertEquals(3600L, MergeDialog.parseShift("+1"));
        assertEquals(3600L, MergeDialog.parseShift(" 1 "));
        assertEquals(-30L * 60, MergeDialog.parseShift("-0:30"));
        assertEquals(15L, MergeDialog.parseShift("0:00:15"));
        assertEquals(-(2 * 3600L + 5 * 60 + 7), MergeDialog.parseShift("−2:05:07".replace('−', '-')));
        assertNull(MergeDialog.parseShift("1:60"));
        assertNull(MergeDialog.parseShift("half an hour"));
        assertNull(MergeDialog.parseShift("1:2:3:4"));
        assertEquals("", MergeDialog.formatShift(0));
        assertEquals("+1:00", MergeDialog.formatShift(3600));
        assertEquals("-0:30", MergeDialog.formatShift(-1800));
        assertEquals("+0:00:15", MergeDialog.formatShift(15));
        for (long s : new long[]{1, -59, 3599, 86_400, -90_061}) {
            assertEquals(s, MergeDialog.parseShift(MergeDialog.formatShift(s)));
        }
    }

    @Test
    void detectsFormatsAndShowsTheFirstTimeStamp() {
        MergeDialog.Editor e = editor(true, true, false, false);
        assertEquals("ISO", e.rows.get(0).detected.name());
        assertEquals("2026-12-08 14:03:11,123", e.model.getValueAt(0, 2));
        assertEquals("08.12.2026 14:03:11", e.model.getValueAt(1, 2));
        assertNull(e.rows.get(2).detected);
        assertNull(e.model.getValueAt(2, 2));
        e.model.setValueAt("yyyyMMdd-HHmmss", 2, 3);
        assertEquals("20261208-140311", e.model.getValueAt(2, 2));
    }

    @Test
    void theNameFollowsTheCheckedFilesUntilTyped() {
        MergeDialog.Editor e = editor(true, true, false, false);
        assertEquals("app.log + db.log", e.name.getText());
        e.model.setValueAt(true, 2, 0);
        assertEquals("app.log + db.log + odd.log", e.name.getText());
        e.name.setText("Backend");
        e.model.setValueAt(false, 2, 0);
        assertEquals("Backend", e.name.getText());
    }

    @Test
    void colorsGoByThePlaceAmongTheCheckedFiles() {
        MergeDialog.Editor e = editor(true, false, true, true);
        assertEquals(0, e.colorIndex(0));
        assertEquals(-1, e.colorIndex(1));
        assertEquals(1, e.colorIndex(2));
        assertEquals(2, e.colorIndex(3));
        e.table.setRowSelectionInterval(3, 3);
        e.move(-1);
        assertEquals("plain.log", e.rows.get(2).fileName());
        assertEquals(1, e.colorIndex(2));
        assertEquals(2, e.table.getSelectedRow(), "the moved file stays selected");
    }

    @Test
    void problems() {
        MergeDialog.Editor e = editor(true, false, false, false);
        assertEquals(tr("merge.needTwoChecked"), e.problem());
        e.model.setValueAt(true, 1, 0);
        assertNull(e.problem());
        e.model.setValueAt("half", 1, 4);
        assertEquals(tr("merge.badShift", "db.log", "half"), e.problem());
        assertEquals(e.problem(), e.problem.getText());
        e.model.setValueAt("-1", 1, 4);
        e.model.setValueAt("yyyy-MM-dd 'HH", 0, 3);
        assertTrue(e.problem().startsWith(tr("merge.badPattern", "app.log", "")), e.problem());
        e.model.setValueAt("", 0, 3);
        assertNull(e.problem());
        e.model.setValueAt(true, 3, 0);
        assertNull(e.problem(), "no time stamps is only a warning");
        assertEquals(tr("merge.noTimeStampWarning", "plain.log"), e.problem.getText());
    }

    @Test
    void theResultListsTheCheckedFilesInTheirOrder() {
        MergeDialog.Editor e = editor(true, true, true, false);
        e.model.setValueAt("yyyyMMdd-HHmmss", 2, 3);
        e.model.setValueAt("+0:30", 1, 4);
        e.table.setRowSelectionInterval(2, 2);
        e.move(-1);
        e.move(-1);
        FileEntry r = e.result();
        assertTrue(r.isMerged());
        assertEquals("odd.log + app.log + db.log", r.getName());
        List<FileEntry> m = r.getMerge();
        assertEquals(List.of(dir.resolve("odd.log").toString(), dir.resolve("app.log").toString(),
                dir.resolve("db.log").toString()), m.stream().map(FileEntry::getPath).toList());
        assertEquals("yyyyMMdd-HHmmss", m.get(0).getTimeFormat());
        assertNull(m.get(1).getTimeFormat(), "detected formats are found again when opened");
        assertEquals(0L, m.get(1).getTimeShift());
        assertEquals(1800L, m.get(2).getTimeShift());
        assertEquals(m.get(0).getPath(), r.getPath(), "older versions open the first file");
        assertFalse(m.stream().anyMatch(FileEntry::isMerged));
    }

    @Test
    void anEditedMergeKeepsItsName() {
        List<MergeDialog.Candidate> c = List.of(
                new MergeDialog.Candidate(files.get(0), true, null, 0),
                new MergeDialog.Candidate(files.get(1), true, "dd.MM.yyyy HH:mm:ss", -3600));
        MergeDialog.Editor e = new MergeDialog.Editor(c, "Backend", f -> SAMPLES.get(f.path().getFileName()
                .toString()), Color.WHITE);
        assertEquals("Backend", e.name.getText());
        assertEquals("-1:00", e.model.getValueAt(1, 4));
        assertEquals("dd.MM.yyyy HH:mm:ss", e.model.getValueAt(1, 3));
        e.model.setValueAt(false, 1, 0);
        assertEquals("Backend", e.name.getText());
    }
}
