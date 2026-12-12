package com.example.waitlist;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Scanner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;

/** Minimal CLI adapter; business rules remain in CourseOffering. */
public final class WaitlistCli {
    private static final Logger LOG = LoggerFactory.getLogger(WaitlistCli.class);
    private static final String HELP = """
            Commands:
              register ID [COURSE...]  add or update a learner and their completed courses
              enroll ID                take a seat, or join the waitlist if full
              drop ID                  give up a seat or leave the waitlist
              show                     list enrolled and waitlisted learners
              metrics                  print monitoring data
              help                     show this list
              quit                     exit""";
    private static final int CAPACITY = 2;
    private static final String PREREQUISITE = "CS101";
    /** Built from the same constants as the offering, so a journal can never drift from the live configuration. */
    private static final String JOURNAL_HEADER = "v1 capacity=" + CAPACITY + " prerequisites=" + PREREQUISITE;

    private WaitlistCli() { }

    private static boolean changesState(Status status) {
        return switch (status) {
            case REGISTERED, ENROLLED, WAITLISTED, DROPPED, LEFT_WAITLIST -> true;
            default -> false;
        };
    }

    private static CommandJournal openJournal(String path, CourseOffering offering) throws IOException {
        try {
            return CommandJournal.open(Path.of(path), JOURNAL_HEADER, offering);
        } catch (IOException exception) {
            System.err.println("Cannot open journal " + path + ": " + exception.getMessage()
                    + ". See SECURITY.md for how to restore the backup.");
            throw exception;
        }
    }

    static String explain(Status status) {
        return switch (status) {
            case REGISTERED -> "Learner record saved.";
            case ENROLLED -> "Seat confirmed.";
            case WAITLISTED -> "Course is full; added to the waitlist.";
            case DROPPED -> "Seat released.";
            case LEFT_WAITLIST -> "Removed from the waitlist.";
            case ALREADY_ENROLLED -> "Nothing changed: already enrolled.";
            case ALREADY_WAITLISTED -> "Nothing changed: already on the waitlist.";
            case NOT_REGISTERED_IN_COURSE -> "Nothing changed: not enrolled or waitlisted.";
            case INELIGIBLE -> "Prerequisites missing. Use register to record completed courses.";
            case UNKNOWN_LEARNER -> "Unknown learner. Use register first.";
            case INVALID_REQUEST -> "Invalid input. Type help to see the commands.";
            case UPDATE_CONFLICTS_WITH_ENROLLMENT -> "Not saved: this would remove a prerequisite while enrolled.";
        };
    }

    /** Starts the interactive adapter; domain rules are intentionally delegated to CourseOffering. */
    public static void main(String[] args) throws IOException {
        CourseOffering offering = new CourseOffering(CAPACITY, java.util.List.of(PREREQUISITE));
        String journalPath = System.getenv("WAITLIST_JOURNAL");
        // Replay before serving metrics. A bad journal stops startup rather than losing state silently.
        CommandJournal journal = journalPath == null ? null
                : openJournal(journalPath, offering);
        String metricsHost = System.getenv().getOrDefault("WAITLIST_METRICS_HOST", "127.0.0.1");
        MetricsHttpServer metricsServer = null;
        try {
            int metricsPort = Integer.parseInt(System.getenv().getOrDefault("WAITLIST_METRICS_PORT", "9464"));
            metricsServer = new MetricsHttpServer(offering, metricsHost, metricsPort,
                    System.getenv("WAITLIST_METRICS_TOKEN"));
            metricsServer.start();
            System.out.printf("Metrics: http://%s:%d/metrics | Health: http://%s:%d/health%n",
                    metricsHost, metricsServer.port(), metricsHost, metricsServer.port());
        } catch (IllegalArgumentException exception) {
            LOG.warn("Metrics server not started: {}. The CLI remains available.", exception.getMessage());
        } catch (IOException exception) {
            LOG.warn("Observability HTTP server could not start; CLI remains available", exception);
        }
        System.out.println("Capacity " + CAPACITY + ", prerequisite " + PREREQUISITE + ".\n" + HELP);
        try (Scanner scanner = new Scanner(System.in)) {
            while (scanner.hasNextLine()) {
                String line = scanner.nextLine().trim();
                if (line.isEmpty()) continue;
                if (line.length() > 1000 || line.chars().anyMatch(ch -> Character.isISOControl(ch) && ch != '\t')) {
                    System.out.println("rejected: input is too long or contains control characters");
                    continue;
                }
                String[] parts = line.split("\\s+");
                String command = parts[0].toLowerCase(Locale.ROOT);
                if (command.equals("quit")) break;
                if (command.equals("help")) {
                    System.out.println(HELP);
                    continue;
                }
                if (command.equals("show")) {
                    CourseOffering.Snapshot s = offering.snapshot();
                    System.out.printf("enrolled=%s waitlist=%s%n", s.enrolled(), s.waitlisted());
                    continue;
                }
                if (command.equals("metrics")) {
                    System.out.print(offering.metricsScrape());
                    continue;
                }
                Result result;
                if (command.equals("register") && parts.length >= 2) {
                    result = offering.registerLearner(parts[1], Arrays.asList(parts).subList(2, parts.length));
                } else if (parts.length == 2 && command.equals("enroll")) result = offering.enroll(parts[1]);
                else if (parts.length == 2 && command.equals("drop")) result = offering.drop(parts[1]);
                else { System.out.println("Unknown command or wrong arguments. Type help."); continue; }
                if (journal != null && changesState(result.status())) {
                    parts[0] = command;
                    try {
                        journal.record(String.join(" ", parts));
                    } catch (IOException exception) {
                        // Stop: continuing would accept changes that a restart would lose.
                        LOG.error("Change was NOT saved; stopping. Check disk space and permissions.", exception);
                        throw exception;
                    }
                }
                System.out.println(result.status().name().toLowerCase(Locale.ROOT) +
                        (result.promoted().isEmpty() ? "" : " promoted=" + result.promoted())
                        + " - " + explain(result.status()));
            }
        } finally {
            if (metricsServer != null) metricsServer.close();
            if (journal != null) journal.close();
        }
    }
}
