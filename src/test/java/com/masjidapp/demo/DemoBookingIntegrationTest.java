package com.masjidapp.demo;

import com.fasterxml.jackson.databind.JsonNode;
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

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** masjidguide.com: a masjid books a 20-minute demo call in a free slot. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.demo.notify-email=team@example.com")
class DemoBookingIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoBookingRepository repository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    @Test
    void freeTimesAreWeekdaysAtLeastTwelveHoursAhead() throws Exception {
        JsonNode days = slots();
        assertThat(days.size()).isGreaterThan(5);
        Instant earliest = Instant.now().plus(12, ChronoUnit.HOURS).minusSeconds(60);
        for (JsonNode day : days) {
            DayOfWeek dow = LocalDate.parse(day.get("date").asText()).getDayOfWeek();
            assertThat(dow).isNotIn(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
            for (JsonNode slot : day.get("slots")) {
                assertThat(Instant.parse(slot.get("startsAt").asText())).isAfter(earliest);
                assertThat(slot.get("time").asText()).matches("\\d\\d:\\d\\d");
            }
        }
    }

    @Test
    void aSlotCanBeBookedOnce() throws Exception {
        String startsAt = firstSlot();

        mvc.perform(book(startsAt, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.startsAt").value(startsAt))
                .andExpect(jsonPath("$.data.zone").value("Europe/London"));
        assertThat(repository.findAll()).singleElement().satisfies(b -> {
            assertThat(b.getMasjidName()).isEqualTo("Masjid Abu Bakar");
            assertThat(b.getTopics()).isEqualTo("Community app, Masjid TV");
        });
        verify(emailService).send(eq("team@example.com"), startsWith("Demo booked: Masjid Abu Bakar"), anyString(), anyString());
        verify(emailService).send(eq("imran@example.com"), startsWith("Your Masjid Guide call"), anyString(), anyString());

        assertThat(slots().toString()).doesNotContain(startsAt);
        mvc.perform(book(startsAt, null)).andExpect(status().isConflict());
    }

    @Test
    void aBotFillingTheHiddenFieldIsToldItWorked() throws Exception {
        mvc.perform(book(firstSlot(), "https://spam.example")).andExpect(status().isCreated());
        assertThat(repository.count()).isZero();
        verify(emailService, never()).send(anyString(), anyString(), anyString());
        verify(emailService, never()).send(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void onlyOfferedTimesAndValidDetailsAreAccepted() throws Exception {
        mvc.perform(book("2031-01-01T03:17:00Z", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.startsAt").exists());
        mvc.perform(post("/public/demo/bookings").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "startsAt", firstSlot(), "name", "Imran", "email", "not-an-email",
                                "masjidName", "Masjid Abu Bakar", "town", "Dartford"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.email").exists());
    }

    private JsonNode slots() throws Exception {
        String body = mvc.perform(get("/public/demo/slots"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("data");
    }

    private String firstSlot() throws Exception {
        return slots().get(0).get("slots").get(0).get("startsAt").asText();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder book(
            String startsAt, String website) throws Exception {
        var body = new java.util.HashMap<String, Object>(Map.of(
                "startsAt", startsAt, "name", "Imran Khan", "email", "imran@example.com",
                "masjidName", "Masjid Abu Bakar", "town", "Dartford",
                "topics", java.util.List.of("Community app", "Masjid TV")));
        if (website != null) body.put("website", website);
        return post("/public/demo/bookings").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
    }
}
