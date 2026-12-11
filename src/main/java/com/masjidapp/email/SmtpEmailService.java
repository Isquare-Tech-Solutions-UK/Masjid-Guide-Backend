package com.masjidapp.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;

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
        deliver(subject, () -> mailSender.send(message));
    }

    /** HTML with a plain-text alternative, and the logo attached inline. */
    @Override
    public void send(String to, String subject, String text, String html) {
        deliver(subject, () -> {
            MimeMessage message = mailSender.createMimeMessage();
            try {
                MimeMessageHelper helper = new MimeMessageHelper(message,
                        MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, StandardCharsets.UTF_8.name());
                helper.setFrom(from);
                helper.setTo(to);
                helper.setSubject(subject);
                helper.setText(text, html);
                helper.addInline(BrandedEmail.LOGO_CID, new ClassPathResource(BrandedEmail.LOGO_RESOURCE), "image/png");
            } catch (MessagingException ex) {
                throw new IllegalStateException("Could not build the email", ex);
            }
            mailSender.send(message);
        });
    }

    private void deliver(String subject, Runnable send) {
        try {
            send.run();
            log.info("Email sent: subject='{}'", subject);
        } catch (MailException | IllegalStateException ex) {
            // The caller's action (a reset request, an onboarding) still succeeds;
            // staff can resend an invitation.
            log.error("Email failed: subject='{}', error={}", subject, ex.getMessage());
        }
    }
}
