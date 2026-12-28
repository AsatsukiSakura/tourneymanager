package com.tourneymanager.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-process stub of the osu! OAuth + API v2 endpoints so tests never touch the network.
 * Responses are queued per path; when a queue is empty the default response for that path is used.
 */
public final class OsuStubServer implements AutoCloseable {
    public record StubResponse(int status, String body, Map<String, String> headers) {
        public static StubResponse json(int status, String body) {
            return new StubResponse(status, body, Map.of());
        }
    }

    public record RecordedRequest(String method, String path, String authorization, String body, String query) {
    }

    private final HttpServer server;
    private volatile java.util.function.Consumer<String> beforeReply = path -> {};

    public void beforeReply(java.util.function.Consumer<String> action) {
        beforeReply = action;
    }
    private final Map<String, Deque<StubResponse>> queued = new ConcurrentHashMap<>();
    private final Map<String, StubResponse> defaults = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();

    public OsuStubServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        server.createContext("/", this::handle);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void reset() {
        beforeReply = path -> {};
        queued.clear();
        defaults.clear();
        hits.clear();
        requests.clear();
    }

    public void setDefault(String path, StubResponse response) {
        defaults.put(path, response);
    }

    public void enqueue(String path, StubResponse response) {
        queued.computeIfAbsent(path, k -> new ArrayDeque<>()).addLast(response);
    }

    public int hits(String path) {
        AtomicInteger counter = hits.get(path);
        return counter == null ? 0 : counter.get();
    }

    public List<RecordedRequest> requests() {
        return List.copyOf(requests);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String body;
        try (InputStream in = exchange.getRequestBody()) {
            body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        requests.add(new RecordedRequest(exchange.getRequestMethod(), path,
                exchange.getRequestHeaders().getFirst("Authorization"), body, exchange.getRequestURI().getQuery()));
        hits.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
        beforeReply.accept(path);
        StubResponse response;
        Deque<StubResponse> queue = queued.get(path);
        synchronized (this) {
            response = queue == null ? null : queue.pollFirst();
        }
        if (response == null) {
            response = defaults.getOrDefault(path, StubResponse.json(404, "{\"error\":\"not stubbed\"}"));
        }
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        response.headers().forEach((k, v) -> exchange.getResponseHeaders().add(k, v));
        exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
