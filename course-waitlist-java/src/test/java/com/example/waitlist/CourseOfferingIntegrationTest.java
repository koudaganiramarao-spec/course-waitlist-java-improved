package com.example.waitlist;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises the public API as a complete registration-to-promotion workflow. */
class CourseOfferingIntegrationTest {
    @Test
    void registrationEnrollmentWaitlistDropAndPromotionWorkflow() {
        CourseOffering offering = new CourseOffering(2, List.of("MATH100", "CS100"));

        assertEquals(Status.REGISTERED,
                offering.registerLearner("alice", List.of("MATH100", "CS100")).status());
        assertEquals(Status.REGISTERED,
                offering.registerLearner("bob", List.of("MATH100", "CS100")).status());
        assertEquals(Status.REGISTERED,
                offering.registerLearner("carol", List.of("MATH100", "CS100")).status());
        assertEquals(Status.REGISTERED,
                offering.registerLearner("dave", List.of("MATH100")).status());

        assertEquals(Status.ENROLLED, offering.enroll("alice").status());
        assertEquals(Status.ENROLLED, offering.enroll("bob").status());
        assertEquals(Status.WAITLISTED, offering.enroll("carol").status());
        assertEquals(Status.INELIGIBLE, offering.enroll("dave").status());

        Result drop = offering.drop("alice");
        assertEquals(Status.DROPPED, drop.status());
        assertEquals(List.of("carol"), drop.promoted());
        assertEquals(List.of("bob", "carol"), offering.snapshot().enrolled());
        assertTrue(offering.snapshot().waitlisted().isEmpty());
    }
}
