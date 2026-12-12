package com.example.waitlist;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small JDK HTTP adapter exposing Prometheus metrics and a readiness endpoint. */
public final class MetricsHttpServer implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(MetricsHttpServer.class);
    private static final int MAX_FAILURES_PER_MINUTE = 20;
    private static final long WINDOW_NANOS = 60_000_000_000L;
    private final Object failureLock = new Object();
    private long failureWindowStart = System.nanoTime();
    private int failuresInWindow;
    private final HttpServer server;
    private final ExecutorService executor;

    /**
     * Binds the monitoring endpoints. Bind to loopback by default; expose beyond localhost
     * only behind an authenticated, network-restricted monitoring layer.
     */
    public MetricsHttpServer(CourseOffering offering, String host, int port) throws IOException {
        this(offering, host, port, null);
    }

    /** As above; a token protects /metrics and is mandatory when binding beyond loopback. */
    public MetricsHttpServer(CourseOffering offering, String host, int port, String token) throws IOException {
        if (offering == null) throw new IllegalArgumentException("offering is required");
        if (host == null || host.isBlank()) throw new IllegalArgumentException("host is required");
        if (port < 0 || port > 65_535) throw new IllegalArgumentException("port must be between 0 and 65535");

        boolean secured = token != null && !token.isBlank();
        if (secured && token.length() < 16) {
            throw new IllegalArgumentException("the metrics token must be at least 16 characters");
        }
        InetSocketAddress requested = new InetSocketAddress(host, port);
        if (requested.isUnresolved()) {
            throw new IllegalArgumentException("metrics host cannot be resolved: " + host);
        }
        if (!secured && !requested.getAddress().isLoopbackAddress()) {
            throw new IllegalArgumentException("a metrics token is required for a non-loopback host");
        }

        server = HttpServer.create(requested, 0);
        server.createContext("/metrics", exchange -> {
            if (secured && !authorized(exchange, token)) {
                LOG.warn("metrics_auth_failed remote={}", exchange.getRemoteAddress().getAddress());
                boolean throttled = tooManyFailures();
                respond(exchange, "text/plain; charset=utf-8",
                        throttled ? "too many failed attempts" : "unauthorized", throttled ? 429 : 401);
                return;
            }
            respond(exchange, "text/plain; version=0.0.4; charset=utf-8", offering.metricsScrape(), 200);
        });
        server.createContext("/health", exchange -> {
            CourseOffering.Health health = offering.health();
            // Callers without the token learn only whether the service is up, not seat counts.
            String body = secured && !authorized(exchange, token)
                    ? "{\"status\":\"" + health.status() + "\"}"
                    : "{\"status\":\"" + health.status() + "\",\"enrolled\":"
                    + health.enrolled() + ",\"waitlisted\":" + health.waitlisted()
                    + ",\"capacity\":" + health.capacity()
                    + ",\"journal\":\"" + health.journal() + "\"}";
            respond(exchange, "application/json; charset=utf-8", body,
                    "UP".equals(health.status()) ? 200 : 503);
        });
        executor = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "waitlist-observability");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
    }

    /**
     * Counts a failed login and reports whether failures are arriving too fast. Callers with a valid token
     * are never throttled, so an attacker cannot lock out the real scraper; guessing is just slowed down.
     */
    private boolean tooManyFailures() {
        synchronized (failureLock) {
            long now = System.nanoTime();
            if (now - failureWindowStart > WINDOW_NANOS) {
                failureWindowStart = now;
                failuresInWindow = 0;
            }
            failuresInWindow++;
            return failuresInWindow > MAX_FAILURES_PER_MINUTE;
        }
    }

    private static boolean authorized(HttpExchange exchange, String token) {
        String given = exchange.getRequestHeaders().getFirst("Authorization");
        return given != null && MessageDigest.isEqual(
                given.getBytes(StandardCharsets.UTF_8),
                ("Bearer " + token).getBytes(StandardCharsets.UTF_8));
    }

    public void start() {
        server.start();
        LOG.info("observability_server_started address={}", server.getAddress());
    }

    public int port() {
        return server.getAddress().getPort();
    }

    /** Writes a complete UTF-8 response and always closes the exchange. */
    private static void respond(HttpExchange exchange, String contentType, String body, int status)
            throws IOException {
        try (exchange) {
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(1);
        executor.shutdown();
    }
}
