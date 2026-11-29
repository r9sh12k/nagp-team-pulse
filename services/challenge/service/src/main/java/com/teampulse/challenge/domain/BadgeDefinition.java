package com.teampulse.challenge.domain;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * A badge and its award rule (P4.5), managed by WELLNESS_ADMIN. Definitions take effect only when a
 * new rule version is published ({@code BadgeRulesPublished}); badge-evaluator evaluates the snapshot.
 */
@Entity
@Table(name = "badge_definition")
public class BadgeDefinition extends BaseEntity {

    @Column(name = "code", nullable = false, length = 40, updatable = false)
    private String code;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false, length = 30)
    private BadgeRuleType ruleType;

    @Column(name = "threshold")
    private BigDecimal threshold;

    @Column(name = "activity_type", length = 40)
    private String activityType;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected BadgeDefinition() {
        // for JPA
    }

    public BadgeDefinition(String code, String name, String description, BadgeRuleType ruleType, BigDecimal threshold,
                           String activityType) {
        if (code == null || !code.matches("[A-Z][A-Z0-9_]{1,39}")) {
            throw new InvalidRequestException("code", "code must be UPPER_SNAKE_CASE");
        }
        this.code = code;
        update(name, description, ruleType, threshold, activityType, true);
    }

    public final void update(String newName, String newDescription, BadgeRuleType newRuleType, BigDecimal newThreshold,
                             String newActivityType, boolean newActive) {
        if (newName == null || newName.isBlank()) {
            throw new InvalidRequestException("name", "name is required");
        }
        if (newRuleType == null) {
            throw new InvalidRequestException("ruleType", "ruleType is required");
        }
        if (newRuleType.needsThreshold() && (newThreshold == null || newThreshold.signum() <= 0)) {
            throw new InvalidRequestException("threshold", newRuleType + " needs a positive threshold");
        }
        this.name = newName.trim();
        this.description = newDescription;
        this.ruleType = newRuleType;
        this.threshold = newThreshold;
        this.activityType = newActivityType;
        this.active = newActive;
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public BadgeRuleType getRuleType() { return ruleType; }
    public BigDecimal getThreshold() { return threshold; }
    public String getActivityType() { return activityType; }
    public boolean isActive() { return active; }
}
