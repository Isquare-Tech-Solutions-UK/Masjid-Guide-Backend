package com.masjidapp.email;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** Sends through the SMTP server in spring.mail.*. */
@Slf4j
@RequiredArgsConstructor
public class SmtpEmailService implements EmailService {

    private final JavaMailSender mailSender;

    @Value("${app.email.from:Masjid Guide <no-reply@masjidguide.com>}")
    private String from;

    @Override
    public void send(String to, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        try {
            mailSender.send(message);
            log.info("Email sent: subject='{}'", subject);
        } catch (MailException ex) {
            // The caller's action (a reset request, an onboarding) still succeeds;
            // staff can resend an invitation.
            log.error("Email failed: subject='{}', error={}", subject, ex.getMessage());
        }
    }
}
