package com.teampulse.identity.application.audit;

import com.teampulse.identity.domain.audit.AuditEvent;
import com.teampulse.identity.infrastructure.persistence.AuditEventRepository;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.web.filter.DateRange;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only audit log of administrative changes (invariant I7). Records are written in the same
 * transaction as the change they describe, so the trail can never miss or invent a change.
 */
@Service
public class AuditTrail {

    private final AuditEventRepository events;
    private final JsonMapper jsonMapper;

    public AuditTrail(AuditEventRepository events, JsonMapper jsonMapper) {
        this.events = events;
        this.jsonMapper = jsonMapper;
    }

    /** Records an action by the current employee (or the system when there is none). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String targetType, UUID targetId, Map<String, ?> details) {
        UUID actor = CurrentUser.find().map(TeamPulsePrincipal::employeeId).orElse(null);
        recordAs(actor, action, targetType, targetId, details);
    }

    /** Records an action on behalf of an explicit actor (asynchronous jobs). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordAs(UUID actorId, String action, String targetType, UUID targetId, Map<String, ?> details) {
        String json = details == null || details.isEmpty() ? null : jsonMapper.writeValueAsString(details);
        events.save(new AuditEvent(actorId, action, targetType, targetId, json));
    }

    /** Lists audit events, newest first, filtered by day range and optional actor. */
    @Transactional(readOnly = true)
    public CursorPage<AuditEventView> list(DateRange range, UUID actorId, PageQuery page) {
        Specification<AuditEvent> filter = (root, query, cb) -> cb.conjunction();
        if (range.from() != null) {
            Instant from = range.from().atStartOfDay().toInstant(ZoneOffset.UTC);
            filter = filter.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), from));
        }
        if (range.to() != null) {
            Instant toExclusive = range.to().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
            filter = filter.and((root, query, cb) -> cb.lessThan(root.get("createdAt"), toExclusive));
        }
        if (actorId != null) {
            filter = filter.and((root, query, cb) -> cb.equal(root.get("actorId"), actorId));
        }
        return KeysetPaging.page(events, filter, page, AuditEventView::of);
    }

    /** API view of an audit event. */
    public record AuditEventView(UUID id, UUID actorId, String action, String targetType, UUID targetId,
                                 String details, Instant createdAt) {
        static AuditEventView of(AuditEvent e) {
            return new AuditEventView(e.getId(), e.getActorId(), e.getAction(), e.getTargetType(), e.getTargetId(),
                    e.getDetails(), e.getCreatedAt());
        }
    }

    /** Default audit window when no range is given. */
    public static DateRange defaultRange(LocalDate from, LocalDate to, LocalDate today) {
        return new DateRange(from, to).boundedOrDefault(today, 30);
    }
}
