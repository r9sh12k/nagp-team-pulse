package com.teampulse.tracking.application;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read-only reporting for insight-service's daily reconciliation (P5.4): completed, non-sensitive
 * activity counts per org-path snapshot for one day. Aggregates only — no employee identifiers.
 */
@Service
public class DailyCountsService {

    private final JdbcClient jdbc;

    public DailyCountsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<PathCount> countsFor(UUID orgId, LocalDate day) {
        return jdbc.sql("""
                        SELECT org_path, count(*) FROM activity_event
                        WHERE org_id = :org AND local_date = :day AND status = 'COMPLETED'
                          AND NOT sensitive AND org_path IS NOT NULL
                        GROUP BY org_path""")
                .param("org", orgId).param("day", day)
                .query((rs, n) -> new PathCount(rs.getString(1), rs.getLong(2)))
                .list();
    }

    /** Events logged on a day by employees homed at {@code orgPath}. */
    public record PathCount(String orgPath, long events) {
    }
}
