package com.teampulse.challenge.infrastructure.table;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Single source of truth for the {@code tp-challenge} key schema (Backend.md §7.2):
 *
 * <pre>
 * Item                   PK                       SK                   Notes
 * Challenge projection   CH#&lt;cid&gt;                META                 rules, window, metric, cap, status
 * Enrollment projection  EMP#&lt;emp&gt;               ENROLL#&lt;cid&gt;         team node, alias, opt-in
 * Individual progress    CHP#&lt;cid&gt;#&lt;emp&gt;         TOTAL                points; GSI1 only if opted in (sparse)
 * Team progress          CHT#&lt;cid&gt;               TEAM#&lt;node&gt;          points, members, activeMembers
 * Daily cap              CHD#&lt;cid&gt;#&lt;emp&gt;         DAY#&lt;date&gt;           points, TTL
 * Awarded badge          EMP#&lt;emp&gt;               BADGE#&lt;code&gt;         awardedAt, ruleVersion, emitted
 * Running total          EMP#&lt;emp&gt;               TOT#&lt;type&gt;           for TOTAL_QUANTITY badge rules
 * Rule snapshot          RULES#&lt;org&gt;             SNAPSHOT             from BadgeRulesPublished
 * Award record           AWD#&lt;activityId&gt;        &lt;cid&gt;                points awarded (for retraction), TTL
 * Idempotency marker     EVT#&lt;eventId&gt;           &lt;consumer&gt;#&lt;cid&gt;     TTL 35 d
 * </pre>
 * GSI1 (individual boards): {@code GSI1PK = CH#<cid>#IND}, {@code GSI1SK = points} → top-N by a
 * descending query. Employees who did not opt in never get GSI1 attributes, so they are physically
 * absent from the index (privacy rule P3).
 */
public final class ChallengeKeys {

    public static final String PK = "PK";
    public static final String SK = "SK";
    public static final String GSI1 = "GSI1";
    public static final String GSI1_PK = "GSI1PK";
    public static final String GSI1_SK = "GSI1SK";

    private ChallengeKeys() {
    }

    public static Map<String, AttributeValue> challengeMeta(UUID challengeId) {
        return key("CH#" + challengeId, "META");
    }

    public static Map<String, AttributeValue> enrollment(UUID employeeId, UUID challengeId) {
        return key(employeePk(employeeId), "ENROLL#" + challengeId);
    }

    public static Map<String, AttributeValue> individual(UUID challengeId, UUID employeeId) {
        return key("CHP#" + challengeId + "#" + employeeId, "TOTAL");
    }

    public static Map<String, AttributeValue> team(UUID challengeId, UUID teamNodeId) {
        return key(teamPk(challengeId), "TEAM#" + teamNodeId);
    }

    public static Map<String, AttributeValue> daily(UUID challengeId, UUID employeeId, LocalDate day) {
        return key("CHD#" + challengeId + "#" + employeeId, "DAY#" + day);
    }

    public static Map<String, AttributeValue> badge(UUID employeeId, String badgeCode) {
        return key(employeePk(employeeId), "BADGE#" + badgeCode);
    }

    public static Map<String, AttributeValue> runningTotal(UUID employeeId, String activityType) {
        return key(employeePk(employeeId), "TOT#" + activityType);
    }

    public static Map<String, AttributeValue> ruleSnapshot(UUID orgId) {
        return key("RULES#" + orgId, "SNAPSHOT");
    }

    public static Map<String, AttributeValue> award(UUID activityId, UUID challengeId) {
        return key(awardPk(activityId), challengeId.toString());
    }

    public static String employeePk(UUID employeeId) {
        return "EMP#" + employeeId;
    }

    public static String teamPk(UUID challengeId) {
        return "CHT#" + challengeId;
    }

    public static String awardPk(UUID activityId) {
        return "AWD#" + activityId;
    }

    /** Partition key of the sparse individual-leaderboard index. */
    public static String individualBoardPk(UUID challengeId) {
        return "CH#" + challengeId + "#IND";
    }

    public static final String ENROLL_PREFIX = "ENROLL#";
    public static final String BADGE_PREFIX = "BADGE#";
    public static final String TEAM_PREFIX = "TEAM#";

    private static Map<String, AttributeValue> key(String pk, String sk) {
        return Map.of(PK, AttributeValue.fromS(pk), SK, AttributeValue.fromS(sk));
    }
}
