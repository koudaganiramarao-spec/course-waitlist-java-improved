package com.example.waitlist;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObservabilityTest {
    @Test
    void recordsOperationCountersAndStateGauges() {
        CourseOffering offering = new CourseOffering(1, List.of("CS101"));
        offering.registerLearner("alice", List.of("CS101"));
        offering.enroll("alice");

        String scrape = offering.metricsScrape();
        assertTrue(scrape.contains("waitlist_operations_total"));
        assertTrue(scrape.contains("operation=\"enroll\""));
        assertTrue(scrape.contains("waitlist_learners_enrolled"));
        assertTrue(scrape.contains("waitlist_operation_duration_seconds"));
        assertEquals("UP", offering.health().status());
        assertEquals(1, offering.health().enrolled());
    }

    @Test
    void exposesPrometheusAndHealthHttpEndpoints() throws Exception {
        CourseOffering offering = new CourseOffering(2);
        offering.registerLearner("alice");
        offering.enroll("alice");
        try (MetricsHttpServer server = new MetricsHttpServer(offering, "127.0.0.1", 0)) {
            server.start();
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            URI base = URI.create("http://127.0.0.1:" + server.port());

            HttpResponse<String> health = client.send(HttpRequest.newBuilder(base.resolve("/health"))
                    .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, health.statusCode());
            assertTrue(health.body().contains("\"status\":\"UP\""));

            HttpResponse<String> metrics = client.send(HttpRequest.newBuilder(base.resolve("/metrics"))
                    .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, metrics.statusCode());
            assertTrue(metrics.body().contains("waitlist_operations_total"));
        }
    }
}
