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
