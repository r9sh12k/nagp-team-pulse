package com.teampulse.challenge.application;

import com.teampulse.challenge.domain.BadgeDefinition;
import com.teampulse.challenge.domain.BadgeRuleType;
import com.teampulse.challenge.infrastructure.persistence.BadgeDefinitionRepository;
import com.teampulse.events.ChallengeEvents.BadgeRule;
import com.teampulse.events.ChallengeEvents.BadgeRulesPublished;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.security.CurrentUser;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Badge definitions and versioned rule snapshots (P4.5). Publishing freezes the active definitions into
 * rule version N+1 and emits {@code BadgeRulesPublished}; badge-evaluator awards against that snapshot
 * and never re-awards a badge on re-publish.
 */
@Service
@Transactional
public class BadgeDefinitionService {

    private final BadgeDefinitionRepository definitions;
    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final OutboxWriter outbox;

    public BadgeDefinitionService(BadgeDefinitionRepository definitions, JdbcClient jdbc, JsonMapper jsonMapper,
                                  OutboxWriter outbox) {
        this.definitions = definitions;
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.outbox = outbox;
    }

    @Transactional(readOnly = true)
    public List<BadgeDefinitionView> list() {
        return definitions.findAllByOrderByCodeAsc().stream().map(BadgeDefinitionView::of).toList();
    }

    public BadgeDefinitionView create(BadgeDefinitionView request) {
        definitions.findByCode(request.code()).ifPresent(existing -> {
            throw new ConflictException("Badge " + request.code() + " already exists");
        });
        BadgeDefinition definition = definitions.save(new BadgeDefinition(request.code(), request.name(),
                request.description(), request.ruleType(), request.threshold(), request.activityType()));
        return BadgeDefinitionView.of(definition);
    }

    public BadgeDefinitionView update(String code, BadgeDefinitionView request) {
        BadgeDefinition definition = definitions.findByCode(code)
                .orElseThrow(() -> new ResourceNotFoundException("BadgeDefinition", code));
        definition.update(request.name(), request.description(), request.ruleType(), request.threshold(),
                request.activityType(), request.active());
        return BadgeDefinitionView.of(definition);
    }

    /** Publishes the active definitions as the next rule version of the caller's organization. */
    public PublishedRules publish() {
        UUID orgId = CurrentUser.require().orgId();
        List<BadgeRule> rules = definitions.findByActiveTrueOrderByCodeAsc().stream()
                .map(d -> new BadgeRule(d.getCode(), d.getName(), d.getRuleType().name(), d.getThreshold(),
                        d.getActivityType()))
                .toList();
        int version = jdbc.sql("SELECT coalesce(max(rule_version), 0) + 1 FROM badge_rule_version WHERE org_id = :org")
                .param("org", orgId).query(Integer.class).single();
        jdbc.sql("INSERT INTO badge_rule_version (org_id, rule_version, rules) VALUES (:org, :v, CAST(:rules AS jsonb))")
                .param("org", orgId).param("v", version).param("rules", jsonMapper.writeValueAsString(rules))
                .update();
        outbox.append(new BadgeRulesPublished(orgId, version, rules));
        return new PublishedRules(version, rules.size());
    }

    public record PublishedRules(int ruleVersion, int rules) {
    }

    public record BadgeDefinitionView(String code, String name, String description, BadgeRuleType ruleType,
                                      BigDecimal threshold, String activityType, boolean active) {
        static BadgeDefinitionView of(BadgeDefinition d) {
            return new BadgeDefinitionView(d.getCode(), d.getName(), d.getDescription(), d.getRuleType(),
                    d.getThreshold(), d.getActivityType(), d.isActive());
        }
    }
}
