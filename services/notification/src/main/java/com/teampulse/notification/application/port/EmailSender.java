package com.teampulse.notification.application.port;

/**
 * Port to the email channel: Amazon SES in AWS (ADR-022), SMTP to Mailpit locally. Implementations throw
 * on failure; the dispatcher owns retries so they are never stacked (ADR-019).
 */
public interface EmailSender {

    void send(String to, String subject, String body);
}
