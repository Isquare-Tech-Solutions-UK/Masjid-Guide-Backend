package com.masjidapp.email;

/**
 * Sends emails. The provider is not chosen yet: SMTP works with most of them
 * (SES, Postmark, SendGrid, Mailgun, Brevo), so set spring.mail.* to turn
 * sending on. Without it, emails are only logged.
 */
public interface EmailService {

    /** A plain-text email. */
    void send(String to, String subject, String body);

    /**
     * A branded HTML email (see {@link BrandedEmail}), with the plain text as the
     * fallback for mail apps that don't show HTML. Senders that can't do HTML
     * send the text.
     */
    default void send(String to, String subject, String text, String html) {
        send(to, subject, text);
    }
}
