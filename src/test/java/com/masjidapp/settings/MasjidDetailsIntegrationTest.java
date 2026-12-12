package com.masjidapp.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The My Masjid details screen: organisation, own services and facilities, and the logo. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MasjidDetailsIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Details");
        admin = support.createAdmin(masjid);
        token = adminToken();
    }

    @Test
    void savesOrganisationAndOwnServicesAndShowsThemToMembers() throws Exception {
        JsonNode saved = data(post("/admin/settings").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"  Masjid Abu Bakar ","organisation":"NWKMA","about":"Welcome",
                 "services":{"marriageService":true,"hifzClasses":true,"other":[" Arabic classes ","arabic classes",""]},
                 "facilities":{"parking":true,"stepFreeAccess":true,"library":false,"other":["Lift"]},
                 "capacity":{"mens":700,"womens":0}}
                """));

        assertThat(saved.at("/name").asText()).isEqualTo("Masjid Abu Bakar");
        assertThat(saved.at("/organisation").asText()).isEqualTo("NWKMA");
        assertThat(saved.at("/services/other")).hasSize(1);
        assertThat(saved.at("/services/other/0").asText()).isEqualTo("Arabic classes");

        JsonNode info = memberData(get("/member/masjid"));
        assertThat(info.at("/organisation").asText()).isEqualTo("NWKMA");
        List<String> services = objectMapper.convertValue(info.at("/services"), List.class);
        List<String> facilities = objectMapper.convertValue(info.at("/facilities"), List.class);
        assertThat(services).containsExactly("Marriage Service", "Hifz Classes", "Arabic classes");
        assertThat(facilities).containsExactly("Parking", "Step-free Access", "Lift");
    }

    @Test
    void charityNumberIsKeptUnlessSent() throws Exception {
        JsonNode set = data(post("/admin/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Masjid Abu Bakar\",\"charityNumber\":\" 1180045 \"}"));
        assertThat(set.at("/charityNumber").asText()).isEqualTo("1180045");

        // My Masjid (07.01) doesn't send it: the saved number stays.
        JsonNode kept = data(post("/admin/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Masjid Abu Bakar\"}"));
        assertThat(kept.at("/charityNumber").asText()).isEqualTo("1180045");

        JsonNode cleared = data(post("/admin/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Masjid Abu Bakar\",\"charityNumber\":\"\"}"));
        assertThat(cleared.at("/charityNumber").isNull()).isTrue();
    }

    @Test
    void refusesTooManyOwnServices() throws Exception {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 13; i++) items.append(i == 0 ? "" : ",").append("\"Item ").append(i).append('"');
        mvc.perform(admin(post("/admin/settings")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"M\",\"services\":{\"other\":[" + items + "]}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void replacesLogoAndRemovesTheOldOne() throws Exception {
        when(s3Service.uploadMasjidLogo(any())).thenReturn("https://cdn/logo-1.png", "https://cdn/logo-2.png");

        JsonNode first = data(multipart("/admin/settings/logo").file(png(1024, 1024)));
        assertThat(first.at("/logoUrl").asText()).isEqualTo("https://cdn/logo-1.png");
        verify(s3Service, never()).deleteEventImages(any());

        JsonNode second = data(multipart("/admin/settings/logo").file(png(1200, 1200)));
        assertThat(second.at("/logoUrl").asText()).isEqualTo("https://cdn/logo-2.png");
        verify(s3Service).deleteEventImages(List.of("https://cdn/logo-1.png"));
    }

    @Test
    void refusesSmallOrNonSquareLogos() throws Exception {
        mvc.perform(admin(multipart("/admin/settings/logo").file(png(512, 512)))).andExpect(status().isBadRequest());
        mvc.perform(admin(multipart("/admin/settings/logo").file(png(1200, 1024)))).andExpect(status().isBadRequest());
        mvc.perform(admin(multipart("/admin/settings/logo")
                        .file(new MockMultipartFile("file", "logo.gif", "image/gif", new byte[]{1, 2, 3}))))
                .andExpect(status().isBadRequest());
        verify(s3Service, never()).uploadMasjidLogo(any());
    }

    private static MockMultipartFile png(int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
        return new MockMultipartFile("file", "logo.png", "image/png", out.toByteArray());
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        String body = mvc.perform(admin(request)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private JsonNode memberData(MockHttpServletRequestBuilder request) throws Exception {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("X-API-KEY", API_KEY).header(TenantResolutionFilter.HEADER, masjid.getSlug());
        String body = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private <T extends MockHttpServletRequestBuilder> T admin(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + token)
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
        return request;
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
