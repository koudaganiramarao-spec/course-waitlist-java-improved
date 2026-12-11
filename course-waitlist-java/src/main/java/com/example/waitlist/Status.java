package com.example.waitlist;

/** Stable business outcomes; callers should branch on these values rather than parse messages. */
public enum Status {
    REGISTERED, ENROLLED, WAITLISTED, ALREADY_ENROLLED, ALREADY_WAITLISTED,
    INELIGIBLE, DROPPED, LEFT_WAITLIST, NOT_REGISTERED_IN_COURSE,
    UNKNOWN_LEARNER, INVALID_REQUEST, UPDATE_CONFLICTS_WITH_ENROLLMENT
}
