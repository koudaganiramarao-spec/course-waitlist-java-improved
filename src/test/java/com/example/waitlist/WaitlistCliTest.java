package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class WaitlistCliTest {
    @Test
    void everyStatusHasAnExplanation() {
        for (Status status : Status.values()) {
            assertFalse(WaitlistCli.explain(status).isBlank());
        }
    }
}
