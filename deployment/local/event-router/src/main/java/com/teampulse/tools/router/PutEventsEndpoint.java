package com.teampulse.tools.router;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Minimal emulation of the EventBridge {@code PutEvents} API (AWS JSON 1.1 protocol). Services and Lambdas
 * use the real AWS SDK with {@code AWS_ENDPOINT_URL_EVENTBRIDGE=http://localhost:4010}, so the publishing
 * code path is identical to production. Authentication is not checked: this is a local tool.
 */
public class PutEventsEndpoint implements HttpHandler {

    private static final Logger log = LoggerFactory.getLogger(PutEventsEndpoint.class);
    private static final String TARGET = "AWSEvents.PutEvents";

    private final JsonMapper json;
    private final EventFanOut fanOut;

    public PutEventsEndpoint(JsonMapper json, EventFanOut fanOut) {
        this.json = json;
        this.fanOut = fanOut;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String target = exchange.getRequestHeaders().getFirst("X-Amz-Target");
            if (!"POST".equals(exchange.getRequestMethod()) || !TARGET.equals(target)) {
                respond(exchange, 400, "{\"__type\":\"UnsupportedOperation\",\"message\":\"Only PutEvents is emulated\"}");
                return;
            }
            JsonNode request = json.readTree(exchange.getRequestBody());
            List<Map<String, String>> results = new ArrayList<>();
            for (JsonNode entry : request.path("Entries")) {
                String eventId = UUID.randomUUID().toString();
                String detailType = entry.path("DetailType").asString();
                int consumers = fanOut.deliver(detailType, eventBridgeMessage(eventId, entry));
                log.info("{} from {} -> {} consumer(s)", detailType, entry.path("Source").asString(), consumers);
                results.add(Map.of("EventId", eventId));
            }
            respond(exchange, 200, json.writeValueAsString(Map.of("FailedEntryCount", 0, "Entries", results)));
        } catch (RuntimeException ex) {
            log.error("PutEvents emulation failed", ex);
            respond(exchange, 500, "{\"__type\":\"InternalException\",\"message\":\"router error\"}");
        }
    }

    /** The JSON EventBridge delivers to an SQS target. */
    private String eventBridgeMessage(String eventId, JsonNode entry) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("version", "0");
        message.put("id", eventId);
        message.put("detail-type", entry.path("DetailType").asString());
        message.put("source", entry.path("Source").asString());
        message.put("time", Instant.now().toString());
        message.put("detail", json.readTree(entry.path("Detail").asString()));
        return json.writeValueAsString(message);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/x-amz-json-1.1");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
