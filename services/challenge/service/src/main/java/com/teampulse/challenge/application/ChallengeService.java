package com.teampulse.challenge.application;

import com.teampulse.challenge.domain.Challenge;
import com.teampulse.challenge.domain.Challenge.ChallengeDefinition;
import com.teampulse.challenge.domain.ChallengeStatus;
import com.teampulse.challenge.infrastructure.persistence.ActivityTypeCatalog;
import com.teampulse.challenge.infrastructure.persistence.ChallengeRepository;
import com.teampulse.events.ChallengeEvents.ChallengeCancelled;
import com.teampulse.events.ChallengeEvents.ChallengePublished;
import com.teampulse.events.ChallengeEvents.ChallengeUpdated;
import com.teampulse.events.OrgPaths;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.security.AuthorizationEvaluator;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.Grant;
import com.teampulse.security.NodeType;
import com.teampulse.security.Permission;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.web.error.ApiExceptions.ForbiddenOperationException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.filter.DateRange;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Challenge lifecycle (P4.1). Creators need CHALLENGE_MANAGE on the scope node (403 outside their
 * grants); employees see published challenges on their home path only (404 otherwise).
 */
@Service
@Transactional
public class ChallengeService {

    private final ChallengeRepository challenges;
    private final ActivityTypeCatalog catalog;
    private final AuthorizationEvaluator authz;
    private final OutboxWriter outbox;
    private final Clock clock;

    public ChallengeService(ChallengeRepository challenges, ActivityTypeCatalog catalog, AuthorizationEvaluator authz,
                            OutboxWriter outbox, Clock clock) {
        this.challenges = challenges;
        this.catalog = catalog;
        this.authz = authz;
        this.outbox = outbox;
        this.clock = clock;
    }

    public ChallengeView create(UUID scopeNodeId, ChallengeDefinition definition) {
        String scopePath = authz.requireOrForbidden(Permission.CHALLENGE_MANAGE, scopeNodeId);
        TeamPulsePrincipal me = CurrentUser.require();
        requireNonSensitiveTypes(me.orgId(), definition);
        Challenge.requireValidWindow(definition, LocalDate.now(clock));
        Challenge challenge = new Challenge(scopeNodeId, scopePath, levelOf(scopePath), me.employeeId(), definition);
        challenges.saveAndFlush(challenge);
        return ChallengeView.of(challenge);
    }

    public ChallengeView update(UUID challengeId, long expectedVersion, ChallengeDefinition definition) {
        Challenge challenge = requireManaged(challengeId);
        ETags.verify(expectedVersion, challenge.getVersion());
        requireNonSensitiveTypes(challenge.getOrgId(), definition);
        Challenge.requireValidWindow(definition, LocalDate.now(clock));
        challenge.edit(definition, levelOf(challenge.getScopePath()));
        challenges.flush();
        return ChallengeView.of(challenge);
    }

    public ChallengeView publish(UUID challengeId) {
        Challenge challenge = requireManaged(challengeId);
        challenge.publish(LocalDate.now(clock));
        challenge.activateIfStarted(LocalDate.now(clock));
        challenges.flush();
        outbox.append(new ChallengePublished(ChallengeView.snapshot(challenge)));
        return ChallengeView.of(challenge);
    }

    public ChallengeView cancel(UUID challengeId) {
        Challenge challenge = requireManaged(challengeId);
        challenge.cancel();
        challenges.flush();
        outbox.append(new ChallengeCancelled(ChallengeView.snapshot(challenge)));
        return ChallengeView.of(challenge);
    }

    /** Hourly tick: start published challenges whose window opened. */
    public void activate(Challenge challenge, LocalDate today) {
        if (challenge.activateIfStarted(today)) {
            challenges.flush();
            outbox.append(new ChallengeUpdated(ChallengeView.snapshot(challenge)));
        }
    }

    @Transactional(readOnly = true)
    public ChallengeView get(UUID challengeId) {
        return ChallengeView.of(requireVisible(challengeId));
    }

    /**
     * Lists challenges. {@code managed} = inside my CHALLENGE_MANAGE grants (all statuses); otherwise
     * {@code eligible} = published/active/completed challenges on my home path.
     */
    @Transactional(readOnly = true)
    public CursorPage<ChallengeView> list(boolean managed, List<ChallengeStatus> statuses, List<String> activityTypes,
                                          DateRange range, PageQuery page) {
        TeamPulsePrincipal me = CurrentUser.require();
        Specification<Challenge> filter = managed
                ? (root, query, cb) -> managedBy(me, root, cb)
                : (root, query, cb) -> cb.and(eligibleFor(me, root, cb), cb.notEqual(root.get("status"), ChallengeStatus.DRAFT));
        if (statuses != null && !statuses.isEmpty()) {
            filter = filter.and((root, query, cb) -> root.get("status").in(statuses));
        }
        if (activityTypes != null && !activityTypes.isEmpty()) {
            filter = filter.and((root, query, cb) -> {
                query.distinct(true);
                return root.join("activityTypes").in(activityTypes);
            });
        }
        if (range.from() != null) {
            filter = filter.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("endDate"), range.from()));
        }
        if (range.to() != null) {
            filter = filter.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("startDate"), range.to()));
        }
        return KeysetPaging.page(challenges, filter, page, ChallengeView::of);
    }

    /** A challenge the caller may see: on their home path and not a draft, or within their manage grants. */
    Challenge requireVisible(UUID challengeId) {
        TeamPulsePrincipal me = CurrentUser.require();
        return challenges.findById(challengeId)
                .filter(c -> me.hasPermissionOn(Permission.CHALLENGE_MANAGE, c.getScopePath())
                        || (c.getStatus() != ChallengeStatus.DRAFT && me.isHomedUnder(c.getScopePath())))
                .orElseThrow(() -> ResourceNotFoundException.of("Challenge", challengeId));
    }

    private Challenge requireManaged(UUID challengeId) {
        Challenge challenge = requireVisible(challengeId);
        if (!CurrentUser.require().hasPermissionOn(Permission.CHALLENGE_MANAGE, challenge.getScopePath())) {
            throw new ForbiddenOperationException("Managing this challenge requires CHALLENGE_MANAGE on its scope");
        }
        return challenge;
    }

    private void requireNonSensitiveTypes(UUID orgId, ChallengeDefinition definition) {
        if (definition.activityTypes() == null) {
            return; // the domain rejects the missing list with a precise message
        }
        for (String type : definition.activityTypes()) {
            boolean sensitive = catalog.sensitivity(orgId, type)
                    .orElseThrow(() -> new InvalidRequestException("activityTypes", "Unknown activity type " + type));
            if (sensitive) {
                throw new InvalidRequestException("activityTypes", "Challenges cannot use the sensitive type " + type);
            }
        }
    }

    /** Hierarchy level of a node from the depth of its path (one segment per level). */
    static NodeType levelOf(String path) {
        return NodeType.values()[OrgPaths.nodeIds(path).size() - 1];
    }

    private static Predicate eligibleFor(TeamPulsePrincipal me, Root<Challenge> root, CriteriaBuilder cb) {
        if (me.homePath() == null) {
            return cb.disjunction();
        }
        return cb.or(cb.equal(root.get("scopePath"), me.homePath()),
                cb.like(cb.literal(me.homePath()), cb.concat(root.get("scopePath"), "/%")));
    }

    private static Predicate managedBy(TeamPulsePrincipal me, Root<Challenge> root, CriteriaBuilder cb) {
        List<Predicate> any = new ArrayList<>();
        for (Grant grant : me.grants()) {
            if (grant.permits(Permission.CHALLENGE_MANAGE)) {
                any.add(cb.equal(root.get("scopePath"), grant.path()));
                any.add(cb.like(root.get("scopePath"), grant.path() + "/%"));
            }
        }
        return any.isEmpty() ? cb.disjunction() : cb.or(any.toArray(Predicate[]::new));
    }
}
