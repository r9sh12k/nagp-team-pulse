package com.teampulse.tools.router;

import com.sun.net.httpserver.HttpServer;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.lambda.AwsClients;
import com.teampulse.lambda.LambdaEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Entry point of the local event router. Environment:
 * <ul>
 *   <li>{@code TP_ROUTING_FILE} — path to {@code teampulse-infra/events/routing.yaml} (required)</li>
 *   <li>{@code TP_ROUTER_PORT} — PutEvents endpoint port, default 4010</li>
 *   <li>{@code TP_SQS_ENDPOINT} — ElasticMQ, default http://localhost:9324</li>
 *   <li>{@code TP_TICK_SPEEDUP} — divide scheduler periods (e.g. 15 → reminder tick every minute)</li>
 *   <li>plus the Lambdas' own variables (TP_*_TABLE, AWS_ENDPOINT_URL_DYNAMODB, ...)</li>
 * </ul>
 */
public final class LocalEventRouter {

    private static final Logger log = LoggerFactory.getLogger(LocalEventRouter.class);

    private LocalEventRouter() {
    }

    public static void main(String[] args) throws Exception {
        LambdaEnvironment env = LambdaEnvironment.system();
        Routing routing = Routing.load(Path.of(env.require("TP_ROUTING_FILE")));
        JsonMapper json = EventCodec.defaultMapper();

        SqsClient sqs = SqsClient.builder()
                .endpointOverride(URI.create(env.getOrDefault("TP_SQS_ENDPOINT", "http://localhost:9324")))
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
        LocalTables.ensure(AwsClients.dynamoDb(env));

        ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
        EventFanOut fanOut = new EventFanOut(routing, sqs, workers);
        fanOut.createQueues();

        int port = env.intOrDefault("TP_ROUTER_PORT", 4010);
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", new PutEventsEndpoint(json, fanOut));
        server.setExecutor(workers);
        server.start();

        ScheduledExecutorService ticks = scheduleTicks(routing, fanOut, json, env.intOrDefault("TP_TICK_SPEEDUP", 1));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            ticks.shutdownNow();
            server.stop(1);
            workers.shutdown();
        }, "router-shutdown"));
        log.info("Local event router on :{} with {} consumers and {} schedules", port, routing.consumers().size(),
                routing.schedules().size());
    }

    /** Emulates EventBridge Scheduler: same message shape as the Terraform schedule target input. */
    private static ScheduledExecutorService scheduleTicks(Routing routing, EventFanOut fanOut, JsonMapper json, int speedup) {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        for (Routing.Schedule schedule : routing.schedules().values()) {
            Duration period = parseRate(schedule.expression()).dividedBy(Math.max(1, speedup));
            scheduler.scheduleAtFixedRate(() -> {
                try {
                    fanOut.deliverTo(schedule.target(), tick(json, schedule));
                    log.info("Tick {} -> {}", schedule.detailType(), schedule.target());
                } catch (RuntimeException ex) {
                    log.error("Tick {} failed", schedule.name(), ex);
                }
            }, period.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS);
        }
        return scheduler;
    }

    private static String tick(JsonMapper json, Routing.Schedule schedule) {
        String now = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("eventId", UUID.randomUUID().toString());
        detail.put("type", schedule.detailType().substring(0, schedule.detailType().lastIndexOf(".v")));
        detail.put("version", 1);
        detail.put("occurredAt", now);
        detail.put("data", Map.of("scheduledTime", now));
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("detail-type", schedule.detailType());
        message.put("source", "teampulse.scheduler");
        message.put("detail", detail);
        return json.writeValueAsString(message);
    }

    /** Parses {@code rate(15 minutes)} / {@code rate(1 hour)}. */
    static Duration parseRate(String expression) {
        String inner = expression.replace("rate(", "").replace(")", "").trim();
        String[] parts = inner.split("\\s+");
        long amount = Long.parseLong(parts[0]);
        return switch (parts[1].replaceAll("s$", "")) {
            case "minute" -> Duration.ofMinutes(amount);
            case "hour" -> Duration.ofHours(amount);
            case "day" -> Duration.ofDays(amount);
            default -> throw new IllegalArgumentException("Unsupported schedule expression " + expression);
        };
    }
}
