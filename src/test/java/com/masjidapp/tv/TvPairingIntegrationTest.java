package com.masjidapp.tv;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A masjid TV pairs with its masjid: the TV shows a code, an admin enters it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TvPairingIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;
    private AdminUser admin;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Masjid TV");
        admin = support.createAdmin(masjid);
    }

    @Test
    void tvPairsWithTheAdminsMasjid() throws Exception {
        JsonNode started = start();
        String code = started.at("/data/code").asText();
        String pollToken = started.at("/data/pollToken").asText();
        assertThat(code).hasSize(6).matches("[" + TvPairingService.ALPHABET + "]{6}");
        assertThat(started.at("/data/expiresIn").asLong()).isEqualTo(600);

        mvc.perform(statusRequest(pollToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paired").value(false));

        // Admins type it as they read it off the screen.
        String typed = code.substring(0, 3).toLowerCase() + " · " + code.substring(3);
        mvc.perform(pair(typed))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(masjid.getId().toString()));

        mvc.perform(statusRequest(pollToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paired").value(true))
                .andExpect(jsonPath("$.data.masjid.id").value(masjid.getId().toString()))
                .andExpect(jsonPath("$.data.masjid.slug").value(masjid.getSlug()));
    }

    @Test
    void aCodeCanOnlyBePairedOnce() throws Exception {
        String code = start().at("/data/code").asText();
        mvc.perform(pair(code)).andExpect(status().isOk());
        mvc.perform(pair(code)).andExpect(status().isConflict());
    }

    @Test
    void unknownCodeIsRefused() throws Exception {
        mvc.perform(pair("ZZZZZZ")).andExpect(status().isNotFound());
    }

    @Test
    void wrongPollTokenLearnsNothing() throws Exception {
        start();
        mvc.perform(statusRequest("not-the-token")).andExpect(status().isNotFound());
    }

    @Test
    void pairingNeedsTheApiKey() throws Exception {
        mvc.perform(post("/member/tv/pairing").servletPath("/member/tv/pairing"))
                .andExpect(status().isUnauthorized());
    }

    private JsonNode start() throws Exception {
        String body = mvc.perform(post("/member/tv/pairing").servletPath("/member/tv/pairing").header("X-API-KEY", API_KEY))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private MockHttpServletRequestBuilder statusRequest(String pollToken) {
        return get("/member/tv/pairing/status").servletPath("/member/tv/pairing/status")
                .header("X-API-KEY", API_KEY)
                .header(MemberTvPairingController.POLL_TOKEN_HEADER, pollToken);
    }

    private MockHttpServletRequestBuilder pair(String code) throws Exception {
        return post("/admin/tv/pair").servletPath("/admin/tv/pair")
                .header("Authorization", "Bearer " + adminToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AdminTvController.PairRequest(code)));
    }

    private String adminToken() throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/accessToken").asText();
    }
}
