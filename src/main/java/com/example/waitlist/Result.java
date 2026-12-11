package com.example.waitlist;

import java.util.List;

/** Immutable outcome returned by a course operation, including any learners promoted to seats. */
public record Result(Status status, List<String> promoted) {
    public Result {
        if (status == null) throw new IllegalArgumentException("status is required");
        promoted = promoted == null ? List.of() : List.copyOf(promoted);
    }

    public static Result of(Status status) { return new Result(status, List.of()); }
}
