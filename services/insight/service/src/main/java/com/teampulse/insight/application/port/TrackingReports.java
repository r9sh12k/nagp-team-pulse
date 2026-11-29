package com.teampulse.insight.application.port;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Port to event-tracking-service's read-only reporting endpoint (P5.4 reconciliation). */
public interface TrackingReports {

    /** Completed, non-sensitive activity counts per org-path snapshot for one day. */
    List<PathCount> dailyCounts(UUID orgId, LocalDate day);

    record PathCount(String orgPath, long events) {
    }
}
