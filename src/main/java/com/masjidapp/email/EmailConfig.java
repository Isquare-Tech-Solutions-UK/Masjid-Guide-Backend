package com.masjidapp.email;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.util.StringUtils;

@Configuration
public class EmailConfig {

    /** SMTP when spring.mail.host is set (Boot then provides a JavaMailSender), otherwise log only. */
    @Bean
    public EmailService emailService(ObjectProvider<JavaMailSender> mailSender,
                                     @Value("${spring.mail.host:}") String host) {
        JavaMailSender sender = mailSender.getIfAvailable();
        // An empty SPRING_MAIL_HOST (the compose default) means "not configured".
        return sender != null && StringUtils.hasText(host) ? new SmtpEmailService(sender) : new LoggingEmailService();
    }
}
