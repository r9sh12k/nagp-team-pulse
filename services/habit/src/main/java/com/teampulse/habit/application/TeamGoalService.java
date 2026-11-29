package com.teampulse.habit.application;

import com.teampulse.events.HabitEvents.TeamGoalArchived;
import com.teampulse.events.HabitEvents.TeamGoalCreated;
import com.teampulse.events.HabitEvents.TeamGoalUpdated;
import com.teampulse.habit.domain.ActivityType;
import com.teampulse.habit.domain.HabitPeriod;
import com.teampulse.habit.domain.TeamGoal;
import com.teampulse.habit.domain.TeamGoalParticipant;
import com.teampulse.habit.domain.TeamGoalStatus;
import com.teampulse.habit.infrastructure.persistence.ActivityTypeRepository;
import com.teampulse.habit.infrastructure.persistence.TeamGoalParticipantRepository;
import com.teampulse.habit.infrastructure.persistence.TeamGoalRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.security.AuthorizationEvaluator;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.Grant;
import com.teampulse.security.Permission;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Team goals (P2.3). Managers create goals for nodes inside their grants (403 outside); employees see
 * and join only goals of nodes on their own home path (404 otherwise, so other teams' goals are not
 * even revealed).
 */
@Service
@Transactional
public class TeamGoalService {

    private final TeamGoalRepository goals;
    private final TeamGoalParticipantRepository participants;
    private final ActivityTypeRepository types;
    private final AuthorizationEvaluator authz;
    private final OutboxWriter outbox;

    public TeamGoalService(TeamGoalRepository goals, TeamGoalParticipantRepository participants,
                           ActivityTypeRepository types, AuthorizationEvaluator authz, OutboxWriter outbox) {
        this.goals = goals;
        this.participants = participants;
        this.types = types;
        this.authz = authz;
        this.outbox = outbox;
    }

    public TeamGoalView create(CreateTeamGoal cmd) {
        String nodePath = authz.requireOrForbidden(Permission.TEAM_GOAL_MANAGE, cmd.nodeId());
        ActivityType type = types.findByCode(cmd.activityType())
                .orElseThrow(() -> new InvalidRequestException("activityType", "Unknown activity type " + cmd.activityType()));
        TeamGoal goal = new TeamGoal(cmd.nodeId(), nodePath, cmd.name(), type, cmd.targetValue(), cmd.period(),
                cmd.startDate(), cmd.endDate(), CurrentUser.require().employeeId());
        goals.saveAndFlush(goal);
        outbox.append(new TeamGoalCreated(Snapshots.of(goal)));
        return view(goal, false);
    }

    public TeamGoalView update(UUID goalId, long expectedVersion, UpdateTeamGoal cmd) {
        TeamGoal goal = requireManaged(goalId);
        ETags.verify(expectedVersion, goal.getVersion());
        goal.update(cmd.name(), cmd.targetValue(), cmd.period(), cmd.endDate());
        goals.flush();
        outbox.append(new TeamGoalUpdated(Snapshots.of(goal)));
        return view(goal, isParticipant(goal));
    }

    public void archive(UUID goalId) {
        TeamGoal goal = requireManaged(goalId);
        archiveAndPublish(goal);
    }

    /** Archives all active goals of a node that was archived in identity-service. */
    public int archiveForNode(UUID nodeId) {
        List<TeamGoal> affected = goals.findActiveByNode(nodeId);
        affected.forEach(this::archiveAndPublish);
        return affected.size();
    }

    /** Joining is idempotent: joining twice keeps a single participation. */
    public TeamGoalView join(UUID goalId) {
        TeamGoal goal = requireVisibleToMember(goalId);
        UUID me = CurrentUser.require().employeeId();
        if (participants.findByGoalIdAndEmployeeId(goalId, me).isEmpty()) {
            participants.save(new TeamGoalParticipant(goalId, me));
        }
        return view(goal, true);
    }

    public void leave(UUID goalId) {
        requireVisibleToMember(goalId);
        UUID me = CurrentUser.require().employeeId();
        participants.findByGoalIdAndEmployeeId(goalId, me).ifPresent(participants::delete);
    }

    /**
     * Goals visible to the caller: those on their home path (to join) and those inside their
     * TEAM_GOAL_MANAGE grants (to manage). Optional filters: node, status.
     */
    @Transactional(readOnly = true)
    public CursorPage<TeamGoalView> list(UUID nodeId, List<TeamGoalStatus> statuses, PageQuery page) {
        TeamPulsePrincipal me = CurrentUser.require();
        Specification<TeamGoal> filter = (root, query, cb) -> visibleTo(me, root, cb);
        if (nodeId != null) {
            filter = filter.and((root, query, cb) -> cb.equal(root.get("nodeId"), nodeId));
        }
        if (statuses != null && !statuses.isEmpty()) {
            filter = filter.and((root, query, cb) -> root.get("status").in(statuses));
        }
        return KeysetPaging.page(goals, filter, page, goal -> view(goal, isParticipant(goal)));
    }

    /** Builds "node path is an ancestor-or-self of my home, or inside one of my manage grants". */
    private static Predicate visibleTo(TeamPulsePrincipal me, Root<TeamGoal> root, CriteriaBuilder cb) {
        List<Predicate> any = new ArrayList<>();
        if (me.homePath() != null) {
            any.add(cb.equal(root.get("nodePath"), me.homePath()));
            any.add(cb.like(cb.literal(me.homePath()), cb.concat(root.get("nodePath"), "/%")));
        }
        for (Grant grant : me.grants()) {
            if (grant.permits(Permission.TEAM_GOAL_MANAGE)) {
                any.add(cb.equal(root.get("nodePath"), grant.path()));
                any.add(cb.like(root.get("nodePath"), grant.path() + "/%"));
            }
        }
        return any.isEmpty() ? cb.disjunction() : cb.or(any.toArray(Predicate[]::new));
    }

    private void archiveAndPublish(TeamGoal goal) {
        goal.archive();
        goals.flush();
        outbox.append(new TeamGoalArchived(Snapshots.of(goal)));
    }

    private TeamGoal requireManaged(UUID goalId) {
        TeamGoal goal = goals.findById(goalId).orElseThrow(() -> ResourceNotFoundException.of("TeamGoal", goalId));
        authz.requireOrForbidden(Permission.TEAM_GOAL_MANAGE, goal.getNodeId());
        return goal;
    }

    private TeamGoal requireVisibleToMember(UUID goalId) {
        TeamPulsePrincipal me = CurrentUser.require();
        return goals.findById(goalId)
                .filter(TeamGoal::isActive)
                .filter(goal -> me.isHomedUnder(goal.getNodePath()))
                .orElseThrow(() -> ResourceNotFoundException.of("TeamGoal", goalId));
    }

    private boolean isParticipant(TeamGoal goal) {
        return CurrentUser.find()
                .map(me -> participants.findByGoalIdAndEmployeeId(goal.getId(), me.employeeId()).isPresent())
                .orElse(false);
    }

    private static TeamGoalView view(TeamGoal g, boolean joined) {
        return new TeamGoalView(g.getId(), g.getNodeId(), g.getName(), g.getActivityType(), g.getUnit(),
                g.getTargetValue(), g.getPeriod(), g.getStartDate(), g.getEndDate(), g.getStatus(), joined, g.getVersion());
    }

    public record CreateTeamGoal(UUID nodeId, String name, String activityType, BigDecimal targetValue,
                                 HabitPeriod period, LocalDate startDate, LocalDate endDate) {
    }

    public record UpdateTeamGoal(String name, BigDecimal targetValue, HabitPeriod period, LocalDate endDate) {
    }

    /**
     * API view. Deliberately no participant list or count: team progress is served by insight-service
     * with k-anonymity (rule P2).
     */
    public record TeamGoalView(UUID id, UUID nodeId, String name, String activityType, String unit,
                               BigDecimal targetValue, HabitPeriod period, LocalDate startDate, LocalDate endDate,
                               TeamGoalStatus status, boolean joined, long version) {
    }
}
