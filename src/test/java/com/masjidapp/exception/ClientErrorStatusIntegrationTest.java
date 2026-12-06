package com.masjidapp.exception;

import com.masjidapp.email.EmailService;
import com.masjidapp.service.FcmService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Mistakes in a request are 4xx with the usual error body, never a 500. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ClientErrorStatusIntegrationTest {

    @Autowired private MockMvc mvc;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    @Test
    void anUnknownPathIsNotFound() throws Exception {
        mvc.perform(get("/public/no-such-endpoint"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void theWrongMethodIsNotAllowed() throws Exception {
        mvc.perform(get("/public/local-businesses/interest"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void theWrongContentTypeIsUnsupported() throws Exception {
        mvc.perform(post("/public/local-businesses/interest").contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void aValueOfTheWrongTypeIsABadRequest() {
        var response = new GlobalExceptionHandler().handleTypeMismatch(
                new MethodArgumentTypeMismatchException("december", Integer.class, "month", null, null));
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().getError().getCode()).isEqualTo("BAD_REQUEST");
        assertThat(response.getBody().getError().getMessage()).isEqualTo("Invalid value for 'month'");
    }
}
