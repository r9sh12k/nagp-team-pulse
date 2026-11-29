package com.teampulse.notification.application;

import com.teampulse.notification.application.port.EmailSender;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Table-backed email dispatch queue (P6.4). Jobs are claimed with {@code FOR UPDATE SKIP LOCKED}, sent
 * through a circuit breaker and a send-rate limit, and on failure stay {@code PENDING} with exponential
 * backoff — so an SES outage loses nothing: messages go out after recovery. Bounced or complained
 * addresses are suppressed, never retried.
 */
@Component
@Profile("!migrate")
public class EmailDispatcher {

    static final String CIRCUIT = "ses";
    static final int MAX_ATTEMPTS = 10;
    private static final int BATCH = 20;
    private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);

    private final JdbcClient jdbc;
    private final EmailSender sender;
    private final CircuitBreaker circuit;
    private final SendRateLimiter rateLimiter;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;

    public EmailDispatcher(JdbcClient jdbc, EmailSender sender, CircuitBreakerFactory<?, ?> circuitBreakers,
                           SendRateLimiter rateLimiter, PlatformTransactionManager txManager, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.circuit = circuitBreakers.create(CIRCUIT);
        this.rateLimiter = rateLimiter;
        this.tx = new TransactionTemplate(txManager);
        this.meters = meters;
    }

    @Scheduled(fixedDelayString = "${teampulse.notifications.dispatch-interval:10s}")
    public void dispatch() {
        try {
            tx.executeWithoutResult(status -> claimBatch().forEach(this::deliver));
        } catch (RuntimeException ex) {
            log.error("Email dispatch cycle failed; jobs remain pending", ex);
        }
    }

    private List<Job> claimBatch() {
        return jdbc.sql("""
                        SELECT d.id, r.email, n.title, n.body, d.attempts
                        FROM dispatch_job d
                        JOIN notification n ON n.id = d.notification_id
                        JOIN recipient r ON r.id = n.recipient_id
                        WHERE d.status = 'PENDING' AND d.not_before <= now() AND d.next_attempt_at <= now()
                        ORDER BY d.next_attempt_at
                        LIMIT :batch
                        FOR UPDATE OF d SKIP LOCKED""")
                .param("batch", BATCH)
                .query((rs, n) -> new Job(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5)))
                .list();
    }

    private void deliver(Job job) {
        if (isSuppressed(job.email())) {
            finish(job.id(), "SUPPRESSED", null);
            meters.counter("notifications_sent_total", "channel", "email", "result", "suppressed").increment();
            return;
        }
        try {
            rateLimiter.acquire(2, TimeUnit.SECONDS);
            circuit.run(() -> {
                sender.send(job.email(), job.title(), job.body());
                return null;
            }, failure -> {
                throw new EmailFailedException(failure);
            });
            finish(job.id(), "SENT", null);
            meters.counter("notifications_sent_total", "channel", "email", "result", "sent").increment();
        } catch (RuntimeException ex) {
            retryLater(job, ex);
            meters.counter("notifications_sent_total", "channel", "email", "result", "failed").increment();
        }
    }

    private void retryLater(Job job, RuntimeException ex) {
        int attempts = job.attempts() + 1;
        if (attempts >= MAX_ATTEMPTS) {
            log.error("Email job {} failed permanently after {} attempts", job.id(), attempts);
            finish(job.id(), "FAILED", ex.getMessage());
            return;
        }
        jdbc.sql("""
                        UPDATE dispatch_job SET attempts = :attempts, last_error = left(:error, 1000),
                               next_attempt_at = now() + least(interval '30 seconds' * power(2, :attempts), interval '1 hour')
                        WHERE id = :id""")
                .param("attempts", attempts).param("error", String.valueOf(ex.getMessage())).param("id", job.id())
                .update();
    }

    private void finish(UUID jobId, String status, String error) {
        jdbc.sql("UPDATE dispatch_job SET status = :status, last_error = :error, sent_at = now() WHERE id = :id")
                .param("status", status).param("error", error).param("id", jobId).update();
    }

    private boolean isSuppressed(String email) {
        return jdbc.sql("SELECT count(*) FROM email_suppression WHERE email = lower(:email)")
                .param("email", email).query(Integer.class).single() > 0;
    }

    private record Job(UUID id, String email, String title, String body, int attempts) {
    }

    /** Wraps send failures, including an open circuit, so the job is retried later. */
    static final class EmailFailedException extends RuntimeException {
        EmailFailedException(Throwable cause) {
            super(cause.getMessage(), cause);
        }
    }
}
