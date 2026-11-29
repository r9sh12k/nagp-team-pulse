package com.teampulse.notification.infrastructure.email;

import io.awspring.cloud.sqs.annotation.SqsListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Locale;

/**
 * SES bounce/complaint feedback (SES → SNS → SQS, P6.4): permanently bounced and complaining addresses
 * are added to the suppression list and never emailed again.
 */
@Component
@ConditionalOnExpression("'${teampulse.notifications.ses-feedback-queue:}' != ''")
public class SesFeedbackListener {

    private static final Logger log = LoggerFactory.getLogger(SesFeedbackListener.class);

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public SesFeedbackListener(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @SqsListener("${teampulse.notifications.ses-feedback-queue}")
    public void onFeedback(String body) {
        JsonNode envelope = json.readTree(body);
        JsonNode message = envelope.has("Message") ? json.readTree(envelope.get("Message").asString()) : envelope;
        String type = message.path("notificationType").asString();
        switch (type) {
            case "Bounce" -> {
                if ("Permanent".equals(message.path("bounce").path("bounceType").asString())) {
                    message.path("bounce").path("bouncedRecipients")
                            .forEach(r -> suppress(r.path("emailAddress").asString(), "BOUNCE"));
                }
            }
            case "Complaint" -> message.path("complaint").path("complainedRecipients")
                    .forEach(r -> suppress(r.path("emailAddress").asString(), "COMPLAINT"));
            default -> log.debug("Ignoring SES notification of type {}", type);
        }
    }

    private void suppress(String email, String reason) {
        if (email == null || email.isBlank()) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO email_suppression (email, reason) VALUES (:email, :reason)
                        ON CONFLICT (email) DO NOTHING""")
                .param("email", email.toLowerCase(Locale.ROOT)).param("reason", reason).update();
        log.info("Suppressed an address after an SES {}", reason.toLowerCase(Locale.ROOT));
    }
}
