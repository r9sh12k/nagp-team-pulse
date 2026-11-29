package com.teampulse.notification.infrastructure.email;

import com.teampulse.notification.application.port.EmailSender;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Body;
import software.amazon.awssdk.services.sesv2.model.Content;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.Message;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

/**
 * Email adapters selected by {@code teampulse.notifications.email.provider}: {@code ses} (default) sends
 * through Amazon SES with the sending domain's configuration set (DKIM/SPF/DMARC, bounce handling);
 * {@code smtp} sends to Mailpit in local development.
 */
@Configuration(proxyBeanMethods = false)
@Profile("!migrate")
public class EmailConfig {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "teampulse.notifications.email.provider", havingValue = "ses", matchIfMissing = true)
    SesV2Client sesClient() {
        return SesV2Client.create();
    }

    @Bean
    @ConditionalOnProperty(name = "teampulse.notifications.email.provider", havingValue = "ses", matchIfMissing = true)
    EmailSender sesEmailSender(SesV2Client ses, @Value("${teampulse.notifications.email.from}") String from,
                               @Value("${teampulse.notifications.email.configuration-set}") String configurationSet) {
        return (to, subject, body) -> ses.sendEmail(SendEmailRequest.builder()
                .fromEmailAddress(from)
                .destination(Destination.builder().toAddresses(to).build())
                .configurationSetName(configurationSet)
                .content(EmailContent.builder().simple(Message.builder()
                        .subject(Content.builder().data(subject).charset("UTF-8").build())
                        .body(Body.builder().text(Content.builder().data(body).charset("UTF-8").build()).build())
                        .build()).build())
                .build());
    }

    @Bean
    @ConditionalOnProperty(name = "teampulse.notifications.email.provider", havingValue = "smtp")
    EmailSender smtpEmailSender(JavaMailSender mail, @Value("${teampulse.notifications.email.from}") String from) {
        return (to, subject, body) -> {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(body);
            mail.send(message);
        };
    }
}
