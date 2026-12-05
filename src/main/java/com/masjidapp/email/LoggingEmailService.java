package com.masjidapp.email;

import lombok.extern.slf4j.Slf4j;

/**
 * Used when no SMTP server is configured. Logs that an email would have been
 * sent. The body (which may hold a password link) is logged only at DEBUG.
 */
@Slf4j
public class LoggingEmailService implements EmailService {

    @Override
    public void send(String to, String subject, String body) {
        log.warn("Email not sent (spring.mail.host is not set): subject='{}'", subject);
        log.debug("Unsent email to {}:\n{}", to, body);
    }
}
