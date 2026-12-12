package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JournalObservabilityTest {
    @TempDir Path dir;

    @Test
    void replayIsNotCountedAsNewTrafficAndJournalSizeIsReported() throws IOException {
        Path file = dir.resolve("journal");
        try (CommandJournal journal = CommandJournal.open(file, "h", new CourseOffering(1))) {
            journal.record("register a");
            journal.record("enroll a");
        }
        CourseOffering restarted = new CourseOffering(1);
        try (CommandJournal journal = CommandJournal.open(file, "h", restarted)) {
            String scrape = restarted.metricsScrape();
            assertFalse(scrape.contains("waitlist_operations_total"));
            assertTrue(scrape.contains("waitlist_journal_entries 2.0"));
            assertTrue(scrape.contains("waitlist_journal_replay_seconds"));
            journal.record("drop a");
            assertTrue(restarted.metricsScrape().contains("waitlist_journal_entries 3.0"));
        }
        assertTrue(restarted.metricsScrape().contains("waitlist_journal_write_failures_total 0.0"));
    }
}
