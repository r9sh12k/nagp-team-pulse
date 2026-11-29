package com.teampulse.insight.application;

import com.teampulse.events.OrgPaths;
import com.teampulse.insight.application.port.InsightReadModel;
import com.teampulse.insight.application.port.TrackingReports;
import com.teampulse.insight.application.port.TrackingReports.PathCount;
import com.teampulse.insight.domain.KAnonymity.Cell;
import com.teampulse.insight.infrastructure.table.Granularity;
import com.teampulse.insight.infrastructure.table.InsightKeys;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Daily reconciliation (P5.4): compares one day's event counts per project in {@code tracking_db} (the
 * system of record) with the project rollups in {@code tp-insights} and publishes the drift as
 * {@code insight_reconciliation_drift_pct} (alarm at > 0.5 %, Backend.md §9.3). A drift triggers the
 * rebuild runbook, which re-emits from {@code tracking_db}.
 */
@Component
public class ReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

    private final InsightReadModel readModel;
    private final TrackingReports reports;
    private final Clock clock;
    private final AtomicReference<Double> driftPct = new AtomicReference<>(0.0);

    public ReconciliationJob(InsightReadModel readModel, TrackingReports reports, Clock clock, MeterRegistry meters) {
        this.readModel = readModel;
        this.reports = reports;
        this.clock = clock;
        Gauge.builder("insight_reconciliation_drift_pct", driftPct, AtomicReference::get).register(meters);
    }

    /**
     * Reconciles the day before yesterday (UTC): late in the evening of the reconciled day's latest
     * timezone, activities may still arrive, so "yesterday" would report false drift.
     */
    @Scheduled(cron = "${teampulse.insights.reconciliation-cron:0 30 4 * * *}", zone = "UTC")
    public void reconcile() {
        LocalDate day = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(2);
        long expected = 0;
        long actual = 0;
        for (UUID orgId : readModel.organizations()) {
            try {
                for (PathCount count : reports.dailyCounts(orgId, day)) {
                    UUID leaf = OrgPaths.leaf(count.orgPath());
                    Map<String, Cell> cells = readModel.nodeCells(leaf, Granularity.DAY, List.of(day.toString()),
                            InsightKeys.ALL_TYPES);
                    expected += count.events();
                    actual += cells.containsKey(day.toString()) ? cells.get(day.toString()).events() : 0;
                }
            } catch (RuntimeException ex) {
                log.warn("Reconciliation skipped for one organization: {}", ex.getMessage());
            }
        }
        double drift = expected == 0 ? 0.0 : Math.abs(expected - actual) * 100.0 / expected;
        driftPct.set(drift);
        log.info("Insight reconciliation for {}: expected {} events, found {} (drift {}%)", day, expected, actual,
                String.format("%.3f", drift));
    }
}
