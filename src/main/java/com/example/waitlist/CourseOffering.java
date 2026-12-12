package com.example.waitlist;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/** Thread-safe, in-memory enrollment and FIFO waitlist for a single course offering. */
public final class CourseOffering {
    private final int capacity;
    private final Set<String> prerequisites;
    private final Map<String, Set<String>> completedByLearner = new HashMap<>();
    private final LinkedHashSet<String> enrolled = new LinkedHashSet<>();
    private final LinkedHashSet<String> waitlist = new LinkedHashSet<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final WaitlistObservability observability;
    private volatile BooleanSupplier journalCheck;

    /**
     * Creates one course offering. All mutable enrollment state is guarded by {@link #lock}.
     * @param capacity maximum number of simultaneously enrolled learners
     * @param prerequisites course codes every learner must have completed
     */
    public CourseOffering(int capacity, Collection<String> prerequisites) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
        this.prerequisites = normalizeCourses(prerequisites);
        this.observability = new WaitlistObservability(capacity);
    }

    /** Creates an offering with no prerequisite requirements. */
    public CourseOffering(int capacity) {
        this(capacity, List.of());
    }

    /**
     * Registers or updates a learner's completed courses.
     * An update that would invalidate an already-enrolled learner is rejected atomically.
     * Updating a waitlisted learner may make them eligible for promotion.
     */
    public Result registerLearner(String learnerId, Collection<String> completedCourses) {
        return observability.observe("register", () -> registerLearnerInternal(learnerId, completedCourses));
    }

    private Result registerLearnerInternal(String learnerId, Collection<String> completedCourses) {
        String learner = normalizeIdentifier(learnerId);
        if (learner == null) {
            return Result.of(Status.INVALID_REQUEST);
        }

        final Set<String> courses;
        try {
            courses = normalizeCourses(completedCourses);
        } catch (IllegalArgumentException exception) {
            return Result.of(Status.INVALID_REQUEST);
        }

        lock.lock();
        try {
            if (enrolled.contains(learner) && !courses.containsAll(prerequisites)) {
                return Result.of(Status.UPDATE_CONFLICTS_WITH_ENROLLMENT);
            }
            completedByLearner.put(learner, courses);
            return new Result(Status.REGISTERED, fillSeats());
        } finally {
            observability.updateState(enrolled.size(), waitlist.size());
            lock.unlock();
        }
    }

    /** Registers a learner who has not completed any courses. */
    public Result registerLearner(String learnerId) {
        return registerLearner(learnerId, List.of());
    }

    /**
     * Enrolls an eligible learner or appends them to the FIFO waitlist.
     * Existing queued learners are promoted before a new request can take a free seat.
     */
    public Result enroll(String learnerId) {
        return observability.observe("enroll", () -> enrollInternal(learnerId));
    }

    private Result enrollInternal(String learnerId) {
        String learner = normalizeIdentifier(learnerId);
        if (learner == null) {
            return Result.of(Status.INVALID_REQUEST);
        }

        lock.lock();
        try {
            if (!completedByLearner.containsKey(learner)) {
                return Result.of(Status.UNKNOWN_LEARNER);
            }
            if (enrolled.contains(learner)) {
                return Result.of(Status.ALREADY_ENROLLED);
            }
            if (waitlist.contains(learner)) {
                return Result.of(Status.ALREADY_WAITLISTED);
            }
            if (!isEligible(learner)) {
                return Result.of(Status.INELIGIBLE);
            }

            // Existing waitlisted learners always receive available seats first.
            List<String> promoted = fillSeats();
            if (enrolled.size() < capacity) {
                enrolled.add(learner);
                return new Result(Status.ENROLLED, promoted);
            }

            waitlist.add(learner);
            return new Result(Status.WAITLISTED, promoted);
        } finally {
            observability.updateState(enrolled.size(), waitlist.size());
            lock.unlock();
        }
    }

    /** Drops an enrolled learner (promoting eligible waitlisted learners) or removes them from the queue. */
    public Result drop(String learnerId) {
        return observability.observe("drop", () -> dropInternal(learnerId));
    }

    private Result dropInternal(String learnerId) {
        String learner = normalizeIdentifier(learnerId);
        if (learner == null) {
            return Result.of(Status.INVALID_REQUEST);
        }

        lock.lock();
        try {
            if (!completedByLearner.containsKey(learner)) {
                return Result.of(Status.UNKNOWN_LEARNER);
            }
            if (enrolled.remove(learner)) {
                return new Result(Status.DROPPED, fillSeats());
            }
            if (waitlist.remove(learner)) {
                return Result.of(Status.LEFT_WAITLIST);
            }
            return Result.of(Status.NOT_REGISTERED_IN_COURSE);
        } finally {
            observability.updateState(enrolled.size(), waitlist.size());
            lock.unlock();
        }
    }

    /** Returns an immutable, order-preserving view of the current course state. */
    public Snapshot snapshot() {
        lock.lock();
        try {
            return new Snapshot(List.copyOf(enrolled), List.copyOf(waitlist));
        } finally {
            lock.unlock();
        }
    }

    public int capacity() {
        return capacity;
    }

    /** Lets readiness reflect whether the journal can still be written; set when a journal is opened. */
    void setJournalCheck(BooleanSupplier check) {
        journalCheck = check;
    }

    void setReplaying(boolean value) {
        observability.setReplaying(value);
    }

    void journalReplayed(int entries, long nanos) {
        observability.journalReplayed(entries, nanos);
    }

    void journalAppended() {
        observability.journalAppended();
    }

    void journalWriteFailed() {
        observability.journalWriteFailed();
    }

    /** Prometheus exposition text for the configured registry. */
    public String metricsScrape() {
        return observability.scrape();
    }

    /** Lightweight readiness state; this in-memory service is healthy while invariants hold. */
    public Health health() {
        Snapshot current = snapshot();
        BooleanSupplier check = journalCheck;
        String journal = check == null ? "NONE" : (check.getAsBoolean() ? "UP" : "DOWN");
        boolean healthy = current.enrolled().size() <= capacity
                && Collections.disjoint(current.enrolled(), current.waitlisted())
                && !"DOWN".equals(journal);
        return new Health(healthy ? "UP" : "DOWN", current.enrolled().size(),
                current.waitlisted().size(), capacity, journal);
    }

    /** journal is UP, DOWN, or NONE when no journal is configured. */
    public record Health(String status, int enrolled, int waitlisted, int capacity, String journal) { }

    /**
     * Fills free seats in queue order. Ineligible learners are deliberately retained in place,
     * so becoming eligible later does not silently change their FIFO priority.
     * Caller must hold {@link #lock}.
     */
    private List<String> fillSeats() {
        List<String> promoted = new ArrayList<>();
        Iterator<String> iterator = waitlist.iterator();
        while (iterator.hasNext() && enrolled.size() < capacity) {
            String learner = iterator.next();
            if (isEligible(learner)) {
                iterator.remove();
                enrolled.add(learner);
                promoted.add(learner);
            }
            // Ineligible learners remain queued in their original position.
        }
        return List.copyOf(promoted);
    }

    /** Checks the prerequisite invariant against the learner's latest registered record. */
    private boolean isEligible(String learner) {
        return completedByLearner.getOrDefault(learner, Set.of()).containsAll(prerequisites);
    }

    /** Normalizes identifiers once at the boundary; null signals invalid input. */
    private static String normalizeIdentifier(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    /** Returns a defensive, immutable set of normalized course codes. */
    private static Set<String> normalizeCourses(Collection<String> values) {
        if (values == null) {
            throw new IllegalArgumentException("course collection is required");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("course codes must be non-empty");
            }
            normalized.add(value.trim());
        }
        return Collections.unmodifiableSet(normalized);
    }

    /** Immutable point-in-time view; list order reflects enrollment and FIFO queue order. */
    public record Snapshot(List<String> enrolled, List<String> waitlisted) {
        public Snapshot {
            enrolled = List.copyOf(enrolled);
            waitlisted = List.copyOf(waitlisted);
        }
    }
}
