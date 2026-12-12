package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import org.junit.jupiter.api.Test;

class JsonLogLayoutTest {
    private static String render(String message, Throwable error) {
        LoggerContext context = new LoggerContext();
        context.setMDCAdapter(new LogbackMDCAdapter());
        Logger logger = context.getLogger("test.logger");
        LoggingEvent event = new LoggingEvent(Logger.class.getName(), logger, Level.WARN, message, error, null);
        return new JsonLogLayout().doLayout(event);
    }

    @Test
    void writesOneJsonLineWithTheMainFields() {
        String line = render("operation=enroll status=ENROLLED", null);
        assertTrue(line.startsWith("{\"time\":\""));
        assertTrue(line.contains("\"level\":\"WARN\""));
        assertTrue(line.contains("\"logger\":\"test.logger\""));
        assertTrue(line.contains("\"correlationId\":\"none\""));
        assertTrue(line.contains("\"message\":\"operation=enroll status=ENROLLED\""));
        assertTrue(line.endsWith("}\n"));
        assertEquals(1, line.lines().count());
    }

    @Test
    void escapesQuotesNewlinesAndBackslashesSoTheLineStaysValid() {
        String line = render("say \"hi\"\nnext\\line", null);
        assertTrue(line.contains("say \\\"hi\\\"\\nnext\\\\line"));
        assertEquals(1, line.lines().count());
    }

    @Test
    void includesTheStackTraceAsOneEscapedField() {
        String line = render("failed", new IllegalStateException("boom"));
        assertTrue(line.contains("\"exception\":\""));
        assertTrue(line.contains("IllegalStateException: boom"));
        assertFalse(line.substring(0, line.length() - 1).contains("\n"));
    }
}
