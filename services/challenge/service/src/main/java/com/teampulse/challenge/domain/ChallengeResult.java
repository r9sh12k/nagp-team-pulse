package com.teampulse.challenge.domain;

import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/** Final team standings persisted at close-out (P4.6); aggregates only, no personal data. */
@Entity
@Table(name = "challenge_result")
public class ChallengeResult extends BaseEntity {

    @Column(name = "challenge_id", nullable = false, updatable = false)
    private UUID challengeId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "standings", nullable = false, updatable = false)
    private String standingsJson;

    protected ChallengeResult() {
        // for JPA
    }

    public ChallengeResult(UUID challengeId, String standingsJson) {
        this.challengeId = challengeId;
        this.standingsJson = standingsJson;
    }

    public UUID getChallengeId() { return challengeId; }
    public String getStandingsJson() { return standingsJson; }
}
