package com.teampulse.notification.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Nightly retention (ADR-030): inbox 90 days; completion markers only matter for a few days. */
@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final JdbcClient jdbc;

    public RetentionJob(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(cron = "${teampulse.notifications.retention-cron:0 15 2 * * *}", zone = "UTC")
    @Transactional
    public void purge() {
        int jobs = jdbc.sql("""
                DELETE FROM dispatch_job WHERE notification_id IN
                  (SELECT id FROM notification WHERE created_at < now() - interval '90 days')""").update();
        int notifications = jdbc.sql("DELETE FROM notification WHERE created_at < now() - interval '90 days'").update();
        int markers = jdbc.sql("DELETE FROM completion_marker WHERE local_date < current_date - 3").update();
        log.info("Retention purged {} notifications, {} dispatch jobs, {} completion markers", notifications, jobs, markers);
    }
}
