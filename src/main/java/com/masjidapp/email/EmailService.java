package com.masjidapp.email;

/**
 * Sends plain-text emails. The provider is not chosen yet: SMTP works with
 * most of them (SES, Postmark, SendGrid, Mailgun), so set spring.mail.* to
 * turn sending on. Without it, emails are only logged.
 */
public interface EmailService {

    void send(String to, String subject, String body);
}
