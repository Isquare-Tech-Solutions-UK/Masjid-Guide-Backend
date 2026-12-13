package com.masjidapp.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

class BrandedEmailTest {

    private static String login(String masjidName) {
        return BrandedEmail.loginDetails("Yasir", masjidName, "https://admin.masjidguide.com", "yasir.alnoor",
                "Noor-4827-Kite", 7);
    }

    @Test
    void loginEmailHoldsTheDetailsAndTheLogo() {
        String html = login("Masjid Al-Noor");
        assertThat(html)
                .contains("Assalamu alaikum Yasir,")
                .contains("admin.masjidguide.com")
                .contains("href=\"https://admin.masjidguide.com\"")
                .contains("yasir.alnoor")
                .contains("Noor-4827-Kite")
                .contains("works for 7 days")
                .contains("src=\"cid:" + BrandedEmail.LOGO_CID + "\"");
    }

    @Test
    void everyEmailUsesTheSameLayout() {
        java.util.List<String> all = java.util.List.of(
                login("Masjid Al-Noor"),
                BrandedEmail.invite("Yasir Ahmed", "Masjid Al-Noor", "https://admin.masjidguide.com/reset-password?token=abc",
                        "https://admin.masjidguide.com", 7),
                BrandedEmail.addedToMasjid("Yasir Ahmed", "Imran Khan", "Masjid Al-Noor", "https://admin.masjidguide.com"),
                BrandedEmail.resetPassword("Yasir Ahmed", "Masjid Al-Noor admin",
                        "https://admin.masjidguide.com/reset-password?token=abc", 30),
                BrandedEmail.passwordChanged("Yasir Ahmed", "https://admin.masjidguide.com"),
                BrandedEmail.confirmNewEmail("Yasir Ahmed", "https://admin.masjidguide.com/confirm-email?token=abc",
                        "old@alnoor.org", 24),
                BrandedEmail.emailChanged("Yasir Ahmed", "new@alnoor.org"),
                BrandedEmail.prayerTimesMissing("Yasir Ahmed", "Masjid Al-Noor", "Prayer times missing for tomorrow",
                        "The app, website and TV have no times to show.", "https://admin.masjidguide.com"),
                BrandedEmail.demoBooked("Imran Khan", "Monday 4 January at 11:00", 20),
                BrandedEmail.teamNotice("New demo call booked", "Imran booked a demo call.",
                        java.util.List.of(new BrandedEmail.Detail("Email", "imran@example.com", false))));
        for (String html : all) {
            assertThat(html)
                    .startsWith("<!DOCTYPE html>")
                    .contains("src=\"cid:" + BrandedEmail.LOGO_CID + "\"")
                    .contains("border-top:4px solid #E8A33D")
                    .contains("&copy; Masjid Guide");
        }
    }

    @Test
    void linksBecomeButtonsWithTheLinkAsText() {
        String link = "https://admin.masjidguide.com/reset-password?token=abc";
        assertThat(BrandedEmail.resetPassword("Yasir Ahmed", "Masjid Al-Noor admin", link, 30))
                .contains("Assalamu alaikum Yasir,")
                .contains("href=\"" + link + "\"")
                .contains(">" + link + "</a>")
                .contains("works for 30 minutes");
        assertThat(BrandedEmail.invite("Yasir Ahmed", "Masjid Al-Noor", link, "https://admin.masjidguide.com", 7))
                .contains("Choose your password")
                .contains("works for 7 days");
    }

    @Test
    void aBlankNameStillGreets() {
        assertThat(BrandedEmail.emailChanged("  ", "new@alnoor.org")).contains("Assalamu alaikum,");
    }

    @Test
    void valuesAreEscaped() {
        String html = login("Al <b>Noor</b> & Sons");
        assertThat(html).contains("Al &lt;b&gt;Noor&lt;/b&gt; &amp; Sons").doesNotContain("<b>Noor</b>");
    }

    @Test
    void logoIsOnTheClasspath() {
        assertThat(getClass().getClassLoader().getResource(BrandedEmail.LOGO_RESOURCE)).isNotNull();
    }

    @Test
    void smtpSendsHtmlWithTextAndTheInlineLogo() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        SmtpEmailService service = new SmtpEmailService(sender);
        ReflectionTestUtils.setField(service, "from", "Masjid Guide <no-reply@masjidguide.com>");

        service.send("yasir@alnoor.org", "Your Masjid Guide login", "plain text", login("Masjid Al-Noor"));

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        sent.getValue().writeTo(raw);
        String mime = raw.toString(StandardCharsets.UTF_8);
        assertThat(mime)
                .contains("multipart/related")
                .contains("multipart/alternative")
                .contains("text/plain")
                .contains("text/html")
                .contains("Content-ID: <" + BrandedEmail.LOGO_CID + ">")
                .contains("image/png");
    }

    @Test
    void textOnlySendersFallBackToTheText() {
        StringBuilder got = new StringBuilder();
        EmailService textOnly = (to, subject, body) -> got.append(body);
        textOnly.send("a@b.c", "s", "the text", "<p>html</p>");
        assertThat(got).hasToString("the text");
    }
}
