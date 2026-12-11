package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CliSessionTest {
    @Test
    void runsACompleteSession() throws Exception {
        String commands = String.join("\n", "help", "", "register a CS101", "enroll a",
                "show", "metrics", "drop a", "nonsense", "x".repeat(1001), "quit") + "\n";
        InputStream originalIn = System.in;
        PrintStream originalOut = System.out;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            System.setIn(new ByteArrayInputStream(commands.getBytes(StandardCharsets.UTF_8)));
            System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            WaitlistCli.main(new String[0]);
        } finally {
            System.setIn(originalIn);
            System.setOut(originalOut);
        }
        String text = output.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("Seat confirmed."));
        assertTrue(text.contains("enrolled=[a]"));
        assertTrue(text.contains("Seat released."));
        assertTrue(text.contains("Unknown command"));
        assertTrue(text.contains("rejected:"));
    }
}
