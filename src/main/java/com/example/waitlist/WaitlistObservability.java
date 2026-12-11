package com.example.waitlist;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Records low-cardinality operation metrics and correlation-aware application logs. */
final class WaitlistObservability {
    private static final Logger LOG = LoggerFactory.getLogger(WaitlistObservability.class);

    private final PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    private final AtomicInteger enrolled = new AtomicInteger();
    private final AtomicInteger waitlisted = new AtomicInteger();
    private final AtomicInteger capacity;

    WaitlistObservability(int courseCapacity) {
        this.capacity = new AtomicInteger(courseCapacity);
        registry.gauge("waitlist.learners.enrolled", enrolled);
        registry.gauge("waitlist.learners.waitlisted", waitlisted);
        registry.gauge("waitlist.course.capacity", capacity);
        registry.counter("waitlist.service.initialized").increment();
    }

    /**
     * Wraps a business operation with a correlation ID, outcome counter, duration timer and logs.
     * Keep metric tags low-cardinality: learner IDs and correlation IDs must never be tags.
     */
    <T> T observe(String operation, Supplier<T> action) {
        String correlationId = java.util.UUID.randomUUID().toString();
        MDC.put("correlationId", correlationId);
        Timer.Sample sample = Timer.start(registry);
        try {
            T result = action.get();
            if (result instanceof Result operationResult) {
                Counter.builder("waitlist.operations")
                        .tag("operation", operation)
                        .tag("status", operationResult.status().name().toLowerCase(Locale.ROOT))
                        .register(registry)
                        .increment();
                LOG.info("operation={} status={} promotedCount={}", operation,
                        operationResult.status(), operationResult.promoted().size());
            }
            return result;
        } catch (RuntimeException exception) {
            Counter.builder("waitlist.operation.errors")
                    .tag("operation", operation)
                    .register(registry)
                    .increment();
            LOG.error("operation={} outcome=error", operation, exception);
            throw exception;
        } finally {
            sample.stop(Timer.builder("waitlist.operation.duration")
                    .tag("operation", operation)
                    .publishPercentileHistogram()
                    .register(registry));
            MDC.remove("correlationId");
        }
    }

    /** Refreshes gauges after a state transition while the course lock is still held. */
    void updateState(int enrolledCount, int waitlistedCount) {
        enrolled.set(enrolledCount);
        waitlisted.set(waitlistedCount);
    }

    /** Serializes the registry in Prometheus exposition format. */
    String scrape() {
        return registry.scrape();
    }
}
