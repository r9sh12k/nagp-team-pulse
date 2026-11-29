package com.teampulse.challenge.infrastructure.dynamo;

import com.teampulse.challenge.application.port.ChallengeReadModel;
import com.teampulse.challenge.domain.TeamLeaderboard.TeamTotals;
import com.teampulse.challenge.infrastructure.table.ChallengeKeys;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Reads {@code tp-challenge} with the access patterns of Backend.md §7.2. */
public class DynamoChallengeReadModel implements ChallengeReadModel {

    private final DynamoDbClient dynamo;
    private final String table;

    public DynamoChallengeReadModel(DynamoDbClient dynamo, String table) {
        this.dynamo = dynamo;
        this.table = table;
    }

    @Override
    public List<TeamTotals> teamTotals(UUID challengeId) {
        return dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk AND begins_with(SK, :team)")
                        .expressionAttributeValues(Map.of(
                                ":pk", AttributeValue.fromS(ChallengeKeys.teamPk(challengeId)),
                                ":team", AttributeValue.fromS(ChallengeKeys.TEAM_PREFIX)))
                        .build())
                .items().stream()
                .map(item -> new TeamTotals(
                        UUID.fromString(item.get(ChallengeKeys.SK).s().substring(ChallengeKeys.TEAM_PREFIX.length())),
                        decimal(item, "points"), (int) decimal(item, "members").longValue(),
                        (int) decimal(item, "activeMembers").longValue(),
                        item.containsKey("scoreReachedAt") ? Instant.parse(item.get("scoreReachedAt").s()) : null))
                .toList();
    }

    @Override
    public List<IndividualEntry> topIndividuals(UUID challengeId, int limit) {
        return dynamo.query(QueryRequest.builder().tableName(table)
                        .indexName(ChallengeKeys.GSI1)
                        .keyConditionExpression("GSI1PK = :pk")
                        .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS(ChallengeKeys.individualBoardPk(challengeId))))
                        .scanIndexForward(false)
                        .limit(limit)
                        .build())
                .items().stream()
                .map(item -> new IndividualEntry(item.containsKey("alias") ? item.get("alias").s() : null, decimal(item, "points")))
                .toList();
    }

    @Override
    public Optional<BigDecimal> individualPoints(UUID challengeId, UUID employeeId) {
        Map<String, AttributeValue> item = dynamo.getItem(GetItemRequest.builder().tableName(table)
                .key(ChallengeKeys.individual(challengeId, employeeId)).build()).item();
        return item == null || item.isEmpty() ? Optional.empty() : Optional.of(decimal(item, "points"));
    }

    @Override
    public List<AwardedBadge> badges(UUID employeeId) {
        return dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk AND begins_with(SK, :badge)")
                        .expressionAttributeValues(Map.of(
                                ":pk", AttributeValue.fromS(ChallengeKeys.employeePk(employeeId)),
                                ":badge", AttributeValue.fromS(ChallengeKeys.BADGE_PREFIX)))
                        .build())
                .items().stream()
                .map(item -> new AwardedBadge(
                        item.get(ChallengeKeys.SK).s().substring(ChallengeKeys.BADGE_PREFIX.length()),
                        item.containsKey("name") ? item.get("name").s() : null,
                        item.containsKey("awardedAt") ? Instant.parse(item.get("awardedAt").s()) : null))
                .toList();
    }

    private static BigDecimal decimal(Map<String, AttributeValue> item, String name) {
        AttributeValue v = item.get(name);
        return v == null || v.n() == null ? BigDecimal.ZERO : new BigDecimal(v.n());
    }
}
