package com.example.waitlist;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class CourseOfferingTest {
    private CourseOffering course(int capacity, String... learners) {
        CourseOffering c = new CourseOffering(capacity, List.of("CS101"));
        for (String learner : learners) c.registerLearner(learner, List.of("CS101"));
        return c;
    }

    @Test void availableCapacityAndFullWaitlist() {
        CourseOffering c = course(1, "a", "b");
        assertEquals(Status.ENROLLED, c.enroll("a").status());
        assertEquals(Status.WAITLISTED, c.enroll("b").status());
        assertEquals(List.of("a"), c.snapshot().enrolled());
        assertEquals(List.of("b"), c.snapshot().waitlisted());
    }
    @Test void duplicatesDoNotCreateDuplicateEntries() {
        CourseOffering c = course(1, "a", "b"); c.enroll("a"); c.enroll("b");
        assertEquals(Status.ALREADY_ENROLLED, c.enroll("a").status());
        assertEquals(Status.ALREADY_WAITLISTED, c.enroll("b").status());
        assertEquals(List.of("a"), c.snapshot().enrolled());
        assertEquals(List.of("b"), c.snapshot().waitlisted());
    }
    @Test void dropPromotesFifo() {
        CourseOffering c = course(1, "a", "b", "c");
        c.enroll("a"); c.enroll("b"); c.enroll("c");
        assertEquals(List.of("b"), c.drop("a").promoted());
        assertEquals(List.of("c"), c.drop("b").promoted());
    }
    @Test void prerequisiteFailureIsRejected() {
        CourseOffering c = new CourseOffering(1, List.of("CS101"));
        c.registerLearner("x");
        assertEquals(Status.INELIGIBLE, c.enroll("x").status());
        assertTrue(c.snapshot().enrolled().isEmpty());
        assertTrue(c.snapshot().waitlisted().isEmpty());
    }
    @Test void ineligibleWaitlistedLearnerIsSkippedButRetained() {
        CourseOffering c = course(1, "a", "b", "c");
        c.enroll("a"); c.enroll("b"); c.enroll("c");
        c.registerLearner("b", List.of());
        assertEquals(List.of("c"), c.drop("a").promoted());
        assertEquals(List.of("b"), c.snapshot().waitlisted());
        c.registerLearner("b", List.of("CS101"));
        assertEquals(List.of("b"), c.drop("c").promoted());
    }
    @Test void invalidAndRepeatedDropsDoNotCorruptState() {
        CourseOffering c = course(1, "a", "b"); c.enroll("a"); c.enroll("b"); c.drop("a");
        CourseOffering.Snapshot before = c.snapshot();
        assertEquals(Status.NOT_REGISTERED_IN_COURSE, c.drop("a").status());
        assertEquals(Status.UNKNOWN_LEARNER, c.drop("unknown").status());
        assertEquals(Status.INVALID_REQUEST, c.drop(" ").status());
        assertEquals(before, c.snapshot());
    }
    @Test void waitlistedLearnerCanLeaveQueue() {
        CourseOffering c = course(1, "a", "b"); c.enroll("a"); c.enroll("b");
        assertEquals(Status.LEFT_WAITLIST, c.drop("b").status());
        assertTrue(c.snapshot().waitlisted().isEmpty());
    }
    @Test void invalidRegistrationIsAtomic() {
        CourseOffering c = new CourseOffering(1, List.of("CS101"));
        assertEquals(Status.INVALID_REQUEST, c.registerLearner("x", Arrays.asList("CS101", null)).status());
        assertEquals(Status.UNKNOWN_LEARNER, c.enroll("x").status());
        c.registerLearner(" x ", List.of(" CS101 "));
        assertEquals(Status.ENROLLED, c.enroll("x").status());
    }
    @Test void invalidCapacityAndPrerequisitesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering(0));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering(-1));
        assertThrows(IllegalArgumentException.class, () -> new CourseOffering(1, Arrays.asList("")));
    }
    @Test void enrolledLearnerCannotBeMadeIneligibleByRecordUpdate() {
        CourseOffering c = course(1, "a");
        assertEquals(Status.ENROLLED, c.enroll("a").status());
        CourseOffering.Snapshot before = c.snapshot();
        assertEquals(Status.UPDATE_CONFLICTS_WITH_ENROLLMENT, c.registerLearner("a", List.of()).status());
        assertEquals(before, c.snapshot());
        assertEquals(Status.ALREADY_ENROLLED, c.enroll("a").status());
    }

    @Test void updatedWaitlistedLearnerIsPromotedWhenEligibleAgain() {
        CourseOffering c = course(1, "a", "b");
        c.enroll("a");
        c.enroll("b");
        c.registerLearner("b", List.of());
        assertEquals(List.of("b"), c.snapshot().waitlisted());
        assertTrue(c.drop("a").promoted().isEmpty());
        assertTrue(c.snapshot().enrolled().isEmpty());
        assertEquals(List.of("b"), c.registerLearner("b", List.of("CS101")).promoted());
        assertEquals(List.of("b"), c.snapshot().enrolled());
    }

    @Test void resultAndSnapshotCollectionsAreImmutable() {
        CourseOffering c = course(1, "a", "b");
        c.enroll("a");
        c.enroll("b");
        assertThrows(UnsupportedOperationException.class,
                () -> c.snapshot().waitlisted().add("c"));
        assertThrows(UnsupportedOperationException.class,
                () -> c.drop("a").promoted().add("c"));
    }

    @Test void concurrentEnrollmentNeverExceedsCapacity() throws Exception {
        int count = 40; CourseOffering c = course(4, java.util.stream.IntStream.range(0, count).mapToObj(i -> "u" + i).toArray(String[]::new));
        ExecutorService pool = Executors.newFixedThreadPool(12);
        try {
            List<Callable<Result>> tasks = new ArrayList<>();
            for (int i = 0; i < count; i++) { final String id = "u" + i; tasks.add(() -> c.enroll(id)); }
            for (Future<Result> f : pool.invokeAll(tasks)) assertNotNull(f.get());
        } finally { pool.shutdownNow(); }
        assertEquals(4, c.snapshot().enrolled().size());
        assertEquals(36, c.snapshot().waitlisted().size());
    }

    @Test void nullAndBlankInputsAreRejectedWithoutChangingState() {
        CourseOffering c = course(1, "valid");
        assertEquals(Status.INVALID_REQUEST, c.registerLearner(null, List.of("CS101")).status());
        assertEquals(Status.INVALID_REQUEST, c.registerLearner("new", null).status());
        assertEquals(Status.INVALID_REQUEST, c.enroll(null).status());
        assertEquals(Status.INVALID_REQUEST, c.drop("\t").status());
        assertTrue(c.snapshot().enrolled().isEmpty());
        assertTrue(c.snapshot().waitlisted().isEmpty());
    }

    @Test void prerequisiteMatchingIsTrimmedAndExact() {
        CourseOffering c = new CourseOffering(1, List.of("CS101"));
        c.registerLearner("alice", List.of(" CS101 ", "CS102"));
        assertEquals(Status.ENROLLED, c.enroll("alice").status());
        c.registerLearner("bob", List.of("XCS101"));
        assertEquals(Status.INELIGIBLE, c.enroll("bob").status());
    }

    @Test void highContentionEnrollmentStressPreservesCapacityAndUniqueness() throws Exception {
        for (int round = 0; round < 8; round++) {
            int learners = 250;
            int capacity = 17;
            CourseOffering c = course(capacity,
                    java.util.stream.IntStream.range(0, learners)
                            .mapToObj(i -> "stress-" + i).toArray(String[]::new));
            ExecutorService pool = Executors.newFixedThreadPool(24);
            CountDownLatch ready = new CountDownLatch(24);
            CountDownLatch start = new CountDownLatch(1);
            try {
                List<Future<Result>> futures = new ArrayList<>();
                for (int i = 0; i < learners; i++) {
                    final String id = "stress-" + i;
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new TimeoutException("start gate timed out");
                        }
                        return c.enroll(id);
                    }));
                }
                assertTrue(ready.await(10, TimeUnit.SECONDS), "workers did not become ready");
                start.countDown();
                for (Future<Result> future : futures) assertNotNull(future.get(15, TimeUnit.SECONDS));
            } finally {
                start.countDown();
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
            }
            CourseOffering.Snapshot snapshot = c.snapshot();
            assertEquals(capacity, snapshot.enrolled().size());
            assertEquals(learners - capacity, snapshot.waitlisted().size());
            Set<String> all = new HashSet<>(snapshot.enrolled());
            assertEquals(snapshot.enrolled().size(), all.size());
            assertTrue(Collections.disjoint(snapshot.enrolled(), snapshot.waitlisted()));
            all.addAll(snapshot.waitlisted());
            assertEquals(learners, all.size());
        }
    }
}
