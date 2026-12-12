package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

class MetricsHttpServerSecurityTest {
    private static final String TOKEN = "a-long-enough-token";

    @Test
    void requiresTokenAndGet() throws Exception {
        try (MetricsHttpServer server = new MetricsHttpServer(new CourseOffering(1), "127.0.0.1", 0, TOKEN)) {
            server.start();
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/metrics");
            assertEquals(401, send(HttpRequest.newBuilder(uri)).statusCode());
            assertEquals(401, send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer wrong")).statusCode());
            HttpResponse<String> ok = send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + TOKEN));
            assertEquals(200, ok.statusCode());
            assertEquals("nosniff", ok.headers().firstValue("X-Content-Type-Options").orElse(""));
            assertEquals(405, send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + TOKEN)
                    .POST(HttpRequest.BodyPublishers.noBody())).statusCode());
        }
    }

    @Test
    void healthHidesCountsFromCallersWithoutTheToken() throws Exception {
        try (MetricsHttpServer server = new MetricsHttpServer(new CourseOffering(1), "127.0.0.1", 0, TOKEN)) {
            server.start();
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/health");
            HttpResponse<String> anonymous = send(HttpRequest.newBuilder(uri));
            assertEquals(200, anonymous.statusCode());
            assertTrue(anonymous.body().contains("UP"));
            assertFalse(anonymous.body().contains("capacity"));
            assertTrue(send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + TOKEN))
                    .body().contains("capacity"));
        }
    }

    @Test
    void refusesPublicBindWithoutTokenAndShortTokens() {
        assertThrows(IllegalArgumentException.class,
                () -> new MetricsHttpServer(new CourseOffering(1), "0.0.0.0", 0));
        assertThrows(IllegalArgumentException.class,
                () -> new MetricsHttpServer(new CourseOffering(1), "127.0.0.1", 0, "short"));
    }

    @Test
    void throttlesRepeatedFailuresButStillServesTheRealToken() throws Exception {
        try (MetricsHttpServer server = new MetricsHttpServer(new CourseOffering(1), "127.0.0.1", 0, TOKEN)) {
            server.start();
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/metrics");
            int throttled = 0;
            for (int i = 0; i < 30; i++) {
                if (send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer wrong" + i)).statusCode() == 429) {
                    throttled++;
                }
            }
            assertTrue(throttled > 0);
            assertEquals(200, send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + TOKEN)).statusCode());
        }
    }

    @Test
    void rejectsAHostThatCannotBeResolved() {
        assertThrows(IllegalArgumentException.class,
                () -> new MetricsHttpServer(new CourseOffering(1), "no-such-host.invalid", 0));
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
