package com.masjidapp.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.service.FcmService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** masjidguide.com: a local business asks to hear when the Local tab opens. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.demo.notify-email=team@example.com")
class LocalBusinessInterestIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private LocalBusinessInterestRepository repository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    @Test
    void detailsAreKeptAndTheTeamIsTold() throws Exception {
        mvc.perform(post("/public/local-businesses/interest").contentType(MediaType.APPLICATION_JSON)
                        .content(json(body(null))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ok").value(true));
        assertThat(repository.findAll()).singleElement().satisfies(i -> {
            assertThat(i.getBusinessName()).isEqualTo("Crayford Halal Butchers");
            assertThat(i.getWhatTheyDo()).isEqualTo("Halal butcher");
        });
        verify(emailService).send(eq("team@example.com"), startsWith("Local business interest"), anyString(), anyString());
    }

    @Test
    void missingDetailsAreRefused() throws Exception {
        Map<String, Object> b = body(null);
        b.put("email", "not-an-email");
        b.put("nearestMasjid", "");
        mvc.perform(post("/public/local-businesses/interest").contentType(MediaType.APPLICATION_JSON).content(json(b)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.email").value("Enter a valid email"))
                .andExpect(jsonPath("$.error.details.nearestMasjid").value("Enter your nearest masjid"));
        assertThat(repository.count()).isZero();
    }

    @Test
    void theHoneypotIsIgnoredQuietly() throws Exception {
        mvc.perform(post("/public/local-businesses/interest").contentType(MediaType.APPLICATION_JSON)
                        .content(json(body("https://spam.example"))))
                .andExpect(status().isCreated());
        assertThat(repository.count()).isZero();
        verify(emailService, never()).send(anyString(), anyString(), anyString());
        verify(emailService, never()).send(anyString(), anyString(), anyString(), anyString());
    }

    private Map<String, Object> body(String website) {
        Map<String, Object> b = new HashMap<>();
        b.put("businessName", "Crayford Halal Butchers");
        b.put("email", "info@example.co.uk");
        b.put("nearestMasjid", "Masjid Abu Bakar, Dartford");
        b.put("whatTheyDo", "Halal butcher");
        b.put("website", website);
        return b;
    }

    private String json(Object o) throws Exception {
        return objectMapper.writeValueAsString(o);
    }
}
