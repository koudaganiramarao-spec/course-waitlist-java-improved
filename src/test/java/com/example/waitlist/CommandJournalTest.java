package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandJournalTest {
    @TempDir Path dir;

    @Test
    void restoresStateAndDiscardsPartialLine() throws IOException {
        Path file = dir.resolve("journal");
        Files.writeString(file, "h\nregister a\nregister b\nenroll a\nenroll b\ndrop");
        CourseOffering offering = new CourseOffering(1);
        try (CommandJournal journal = CommandJournal.open(file, "h", offering)) {
            journal.append("drop a");
        }
        assertEquals(List.of("a"), offering.snapshot().enrolled());
        CourseOffering restored = new CourseOffering(1);
        CommandJournal.open(file, "h", restored).close();
        assertEquals(List.of("b"), restored.snapshot().enrolled());
    }

    @Test
    void rejectsMismatchedConfigurationAndCorruptEntries() throws IOException {
        Path file = dir.resolve("journal");
        Files.writeString(file, "h\nnonsense\n");
        assertThrows(IOException.class, () -> CommandJournal.open(file, "other", new CourseOffering(1)));
        assertThrows(IOException.class, () -> CommandJournal.open(file, "h", new CourseOffering(1)));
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
    void backupRestoresState() throws IOException {
        Path file = dir.resolve("journal");
        Files.writeString(file, "h\nregister a\nenroll a\n");
        CommandJournal.open(file, "h", new CourseOffering(1)).close();
        CourseOffering restored = new CourseOffering(1);
        CommandJournal.open(dir.resolve("journal.bak"), "h", restored).close();
        assertEquals(List.of("a"), restored.snapshot().enrolled());
    }
}
