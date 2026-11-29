package com.teampulse.tools.router;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The parsed {@code routing.yaml} — the same file Terraform reads, so local and cloud routing cannot
 * drift (Backend.md §6.3).
 */
public record Routing(Map<String, Consumer> consumers, Map<String, Schedule> schedules) {

    /** A consumer queue and the detail-types routed to it. */
    public record Consumer(String name, String kind, String handler, List<String> events) {
        public boolean isLambda() {
            return "lambda".equals(kind);
        }
    }

    /** A Scheduler tick delivered to a consumer's queue. */
    public record Schedule(String name, String expression, String detailType, String target) {
    }

    /** Consumers subscribed to {@code detailType}. */
    public List<Consumer> subscribersOf(String detailType) {
        return consumers.values().stream().filter(c -> c.events().contains(detailType)).toList();
    }

    /**
     * Loads and validates the file.
     *
     * @throws IllegalArgumentException if the file is structurally invalid
     */
    @SuppressWarnings("unchecked")
    public static Routing load(Path file) throws IOException {
        Map<String, Object> root;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            root = new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
        }
        Map<String, Object> rawConsumers = (Map<String, Object>) require(root, "consumers");
        Map<String, Consumer> consumers = new LinkedHashMap<>();
        rawConsumers.forEach((name, value) -> {
            Map<String, Object> c = (Map<String, Object>) value;
            List<String> events = new ArrayList<>((List<String>) require(c, "events"));
            consumers.put(name, new Consumer(name, (String) require(c, "kind"), (String) c.get("handler"), events));
        });
        Map<String, Schedule> schedules = new LinkedHashMap<>();
        Map<String, Object> rawSchedules = (Map<String, Object>) root.getOrDefault("schedules", Map.of());
        rawSchedules.forEach((name, value) -> {
            Map<String, Object> s = (Map<String, Object>) value;
            String target = (String) require(s, "target");
            if (!consumers.containsKey(target)) {
                throw new IllegalArgumentException("Schedule " + name + " targets unknown consumer " + target);
            }
            schedules.put(name, new Schedule(name, (String) require(s, "expression"), (String) require(s, "detailType"),
                    target));
        });
        return new Routing(Map.copyOf(consumers), Map.copyOf(schedules));
    }

    private static Object require(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        if (value == null) {
            throw new IllegalArgumentException("routing.yaml: missing '" + key + "'");
        }
        return value;
    }
}
