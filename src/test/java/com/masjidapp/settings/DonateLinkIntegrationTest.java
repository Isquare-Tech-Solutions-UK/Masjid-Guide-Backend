package com.masjidapp.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Member masjid info: donations follow the Stripe keys, and TVs get the website's donate page. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DonateLinkIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private SettingsRepository settingsRepository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Donate Link");
    }

    @Test
    void withoutStripeKeysThereAreNoDonations() throws Exception {
        update(s -> {
            s.setWebsiteEnabled(true);
            s.getPayment().setBankAccountName("Masjid");
            s.getPayment().setBankAccountNumber("12345678");
        });

        JsonNode info = info();

        assertThat(info.at("/donationsEnabled").asBoolean()).isFalse();
        assertThat(info.at("/donateUrl").isNull()).isTrue();
    }

    @Test
    void stripeKeysAndALiveWebsiteGiveTheDonatePage() throws Exception {
        update(s -> {
            s.setWebsiteEnabled(true);
            s.setStripePublishableKey("pk_test_123");
            s.setStripeSecretKey("sk_test_123");
        });

        JsonNode info = info();

        assertThat(info.at("/donationsEnabled").asBoolean()).isTrue();
        assertThat(info.at("/donateUrl").asText()).isEqualTo("https://" + masjid.getSlug() + ".masjidguide.com/donate");
    }

    @Test
    void aHiddenDonateSectionOrAnOffWebsiteGivesNoLink() throws Exception {
        update(s -> {
            s.setWebsiteEnabled(true);
            s.setWebsiteShowDonate(false);
            s.setStripePublishableKey("pk_test_123");
            s.setStripeSecretKey("sk_test_123");
        });
        assertThat(info().at("/donationsEnabled").asBoolean()).isTrue();
        assertThat(info().at("/donateUrl").isNull()).isTrue();

        update(s -> {
            s.setWebsiteShowDonate(true);
            s.setWebsiteEnabled(false);
        });
        assertThat(info().at("/donateUrl").isNull()).isTrue();
    }

    private void update(Consumer<MasjidSettings> change) {
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings s = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            if (s.getPayment() == null) s.setPayment(new MasjidSettings.Payment());
            change.accept(s);
            settingsRepository.save(s);
        });
    }

    private JsonNode info() throws Exception {
        String body = mvc.perform(get("/member/masjid").servletPath("/member/masjid")
                        .header("X-API-KEY", API_KEY).header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }
}
