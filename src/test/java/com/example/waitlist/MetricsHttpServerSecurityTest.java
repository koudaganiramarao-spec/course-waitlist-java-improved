package com.example.waitlist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

class MetricsHttpServerSecurityTest {
    @Test
    void requiresTokenAndGet() throws Exception {
        try (MetricsHttpServer server = new MetricsHttpServer(new CourseOffering(1), "127.0.0.1", 0, "secret")) {
            server.start();
            URI uri = URI.create("http://127.0.0.1:" + server.port() + "/metrics");
            assertEquals(401, status(HttpRequest.newBuilder(uri)));
            assertEquals(401, status(HttpRequest.newBuilder(uri).header("Authorization", "Bearer wrong")));
            assertEquals(200, status(HttpRequest.newBuilder(uri).header("Authorization", "Bearer secret")));
            assertEquals(405, status(HttpRequest.newBuilder(uri).header("Authorization", "Bearer secret")
                    .POST(HttpRequest.BodyPublishers.noBody())));
        }
    }

    @Test
    void refusesPublicBindWithoutToken() {
        assertThrows(IllegalArgumentException.class,
                () -> new MetricsHttpServer(new CourseOffering(1), "0.0.0.0", 0));
    }

    private static int status(HttpRequest.Builder request) throws Exception {
        return HttpClient.newHttpClient()
                .send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
