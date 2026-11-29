# Runbook: Insight reconciliation drift > 0.5 %

**Signal.** `insight_reconciliation_drift_pct` (P5.4).

**Steps**

1. Check insight-aggregator errors and its DLQ first; redrive if needed and wait one day.
2. Persistent drift: rebuild into a versioned table by re-emitting from `tracking_db` (not from the archive, ADR-030), verify checksums, then switch the read alias in Parameter Store.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
