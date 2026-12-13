package com.erp.backend.email;

import java.nio.charset.StandardCharsets;

import jakarta.mail.internet.MimeMessage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Sends email over SMTP when spring.mail.host is set (SPRING_MAIL_HOST in production); otherwise only logs
 * who would get which email, so development and a server without an email provider still work.
 */
@Configuration
@EnableScheduling
public class EmailConfig {

    private static final Logger log = LoggerFactory.getLogger(EmailConfig.class);

    @Bean
    @ConditionalOnProperty("spring.mail.host")
    EmailSender smtpEmailSender(JavaMailSender mail, @Value("${app.email.from:Kenttä <noreply@tehty.io>}") String from) {
        return (recipient, subject, body) -> {
            MimeMessage message = mail.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(recipient);
            helper.setSubject(subject);
            helper.setText(body, false);
            mail.send(message);
        };
    }

    @Bean
    @ConditionalOnMissingBean(EmailSender.class)
    EmailSender loggingEmailSender() {
        log.warn("No SMTP server configured (SPRING_MAIL_HOST); emails are logged, not sent.");
        // The body can hold one-time links, so it is logged only at debug level.
        return (recipient, subject, body) -> {
            log.info("Email (not sent, no SMTP server) to {}: {}", recipient, subject);
            log.debug("Email body:\n{}", body);
        };
    }
}
