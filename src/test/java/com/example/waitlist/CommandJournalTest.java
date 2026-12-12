package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandJournalTest {
    @TempDir Path dir;

    private static String entries(String... commands) {
        StringBuilder text = new StringBuilder("h\n");
        for (String command : commands) {
            text.append(CommandJournal.encode(command)).append('\n');
        }
        return text.toString();
    }

    @Test
    void restoresStateAndDiscardsPartialLine() throws IOException {
        Path file = dir.resolve("journal");
        Files.writeString(file, entries("register a", "register b", "enroll a", "enroll b") + "0000");
        CourseOffering offering = new CourseOffering(1);
        try (CommandJournal journal = CommandJournal.open(file, "h", offering)) {
            journal.record("drop a");
        }
        assertEquals(List.of("a"), offering.snapshot().enrolled());
        CourseOffering restored = new CourseOffering(1);
        CommandJournal.open(file, "h", restored).close();
        assertEquals(List.of("b"), restored.snapshot().enrolled());
    }

    @Test
    void rejectsMismatchedConfigurationAndUnchecksummedEntries() throws IOException {
        Path file = dir.resolve("journal");
        Files.writeString(file, "h\nregister a\n");
        assertThrows(IOException.class, () -> CommandJournal.open(file, "other", new CourseOffering(1)));
        assertThrows(IOException.class, () -> CommandJournal.open(file, "h", new CourseOffering(1)));
    }

    @Test
    void detectsSilentCorruption() throws IOException {
        Path file = dir.resolve("journal");
        String good = entries("register a", "enroll a");
        Files.writeString(file, good.replace("enroll a", "enroll b")); // checksum no longer matches
        IOException error = assertThrows(IOException.class,
                () -> CommandJournal.open(file, "h", new CourseOffering(1)));
        assertTrue(error.getMessage().contains("checksum"));
    }

    @Test
    void recoversFromCharacterSplitByCrash() throws IOException {
        Path file = dir.resolve("journal");
        Files.write(file, new byte[] {'h', '\n', 'r', (byte) 0xC3});
        CommandJournal.open(file, "h", new CourseOffering(1)).close();
        assertEquals("h\n", Files.readString(file));
    }

    @Test
    void rejectsSecondWriter() throws IOException {
        Path file = dir.resolve("journal");
        try (CommandJournal first = CommandJournal.open(file, "h", new CourseOffering(1))) {
            assertThrows(IOException.class, () -> CommandJournal.open(file, "h", new CourseOffering(1)));
        }
    }

    @Test
    void backupRestoresStateAndKeepsPreviousCopy() throws IOException {
        Path file = dir.resolve("journal");
        Files.writeString(file, entries("register a", "enroll a"));
        CommandJournal.open(file, "h", new CourseOffering(1)).close();
        CommandJournal.open(file, "h", new CourseOffering(1)).close(); // unchanged: no rotation
        assertTrue(Files.notExists(dir.resolve("journal.bak.1")));
        try (CommandJournal journal = CommandJournal.open(file, "h", new CourseOffering(1))) {
            journal.record("register b");
        }
        CommandJournal.open(file, "h", new CourseOffering(1)).close(); // changed: rotates
        assertTrue(Files.exists(dir.resolve("journal.bak.1")));
        CourseOffering restored = new CourseOffering(1);
        CommandJournal.open(dir.resolve("journal.bak.1"), "h", restored).close();
        assertEquals(List.of("a"), restored.snapshot().enrolled());
    }
}
