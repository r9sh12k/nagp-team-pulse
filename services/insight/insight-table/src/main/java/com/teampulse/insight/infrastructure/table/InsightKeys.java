package com.teampulse.insight.infrastructure.table;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Single source of truth for the {@code tp-insights} key schema (Backend.md §7.2):
 *
 * <pre>
 * Item                 PK                                  SK                     Attributes
 * Node directory       NODE#&lt;node&gt;                         META                   path, name, type, status
 * Children index       CHILDREN#&lt;parent&gt;                   NODE#&lt;child&gt;            name
 * Organizations        ORGS                                ORG#&lt;org&gt;               (reconciliation job)
 * Node rollup          NODE#&lt;node&gt;                         &lt;G&gt;#&lt;period&gt;#T#&lt;type&gt;   sum, events, participants
 * Participant marker   NODE#&lt;node&gt;#&lt;G&gt;#&lt;period&gt;            P#&lt;type&gt;#&lt;hmac(emp)&gt;   TTL
 * Personal daily       EMP#&lt;emp&gt;                           D#&lt;date&gt;#T#&lt;type&gt;       sum, events (owner-only)
 * Team-goal meta       GOAL#&lt;goal&gt;                         META                   nodePath, type, window
 * Team-goal rollup     GOAL#&lt;goal&gt;                         D#&lt;date&gt;                sum, participants
 * Goal marker          GOAL#&lt;goal&gt;#D#&lt;date&gt;                P#&lt;hmac(emp)&gt;           TTL
 * Idempotency marker   EVT#&lt;eventId&gt;                       AGG | GOAL             TTL 35 d
 * </pre>
 * {@code T#ALL} rollups aggregate every non-sensitive type. Sensitive types exist only in personal items
 * (privacy rule P4); employee ids appear in shared items only as HMAC participant markers (rule P2).
 */
public final class InsightKeys {

    public static final String ALL_TYPES = "ALL";
    public static final String META = "META";

    private InsightKeys() {
    }

    public static Map<String, AttributeValue> nodeMeta(UUID nodeId) {
        return key(nodePk(nodeId), META);
    }

    public static Map<String, AttributeValue> child(UUID parentId, UUID childId) {
        return key(childrenPk(parentId), "NODE#" + childId);
    }

    public static Map<String, AttributeValue> organization(UUID orgId) {
        return key("ORGS", "ORG#" + orgId);
    }

    public static Map<String, AttributeValue> nodeRollup(UUID nodeId, Granularity g, String period, String type) {
        return key(nodePk(nodeId), rollupSk(g, period, type));
    }

    public static Map<String, AttributeValue> participantMarker(UUID nodeId, Granularity g, String period, String type,
                                                                String participantHash) {
        return key(nodePk(nodeId) + "#" + g.prefix() + "#" + period, "P#" + type + "#" + participantHash);
    }

    public static Map<String, AttributeValue> personalDaily(UUID employeeId, LocalDate day, String type) {
        return key(employeePk(employeeId), "D#" + day + "#T#" + type);
    }

    public static Map<String, AttributeValue> goalMeta(UUID goalId) {
        return key(goalPk(goalId), META);
    }

    public static Map<String, AttributeValue> goalRollup(UUID goalId, LocalDate day) {
        return key(goalPk(goalId), "D#" + day);
    }

    public static Map<String, AttributeValue> goalMarker(UUID goalId, LocalDate day, String participantHash) {
        return key(goalPk(goalId) + "#D#" + day, "P#" + participantHash);
    }

    public static String nodePk(UUID nodeId) {
        return "NODE#" + nodeId;
    }

    public static String childrenPk(UUID parentId) {
        return "CHILDREN#" + parentId;
    }

    public static String employeePk(UUID employeeId) {
        return "EMP#" + employeeId;
    }

    public static String goalPk(UUID goalId) {
        return "GOAL#" + goalId;
    }

    public static String rollupSk(Granularity g, String period, String type) {
        return g.prefix() + "#" + period + "#T#" + type;
    }

    private static Map<String, AttributeValue> key(String pk, String sk) {
        return Map.of("PK", AttributeValue.fromS(pk), "SK", AttributeValue.fromS(sk));
    }
}
