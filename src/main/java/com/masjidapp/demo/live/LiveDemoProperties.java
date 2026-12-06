package com.masjidapp.demo.live;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The live demo on masjidguide.com: one shared sample masjid that anyone can
 * sign in to, put back to the sample content every {@code resetHours}.
 * Off unless {@code app.demo.live.enabled=true}.
 */
@ConfigurationProperties(prefix = "app.demo.live")
public record LiveDemoProperties(Boolean enabled, String slug, String name, String town, String email, String password,
                                 Integer resetHours, String adminUrl, String websiteUrl) {

    public LiveDemoProperties {
        if (enabled == null) enabled = false;
        if (slug == null || slug.isBlank()) slug = "demo";
        if (name == null || name.isBlank()) name = "Masjid Abu Bakar";
        if (town == null || town.isBlank()) town = "Dartford";
        if (email == null || email.isBlank()) email = "demo@masjidguide.com";
        if (password == null || password.isBlank()) password = "MasjidGuideDemo";
        if (resetHours == null || resetHours <= 0 || 24 % resetHours != 0) resetHours = 2;
        if (adminUrl == null || adminUrl.isBlank()) adminUrl = "https://admin.masjidguide.com";
        if (websiteUrl == null || websiteUrl.isBlank()) websiteUrl = "https://" + slug + ".masjidguide.com";
    }

    public boolean isDemoEmail(String candidate) {
        return enabled && candidate != null && candidate.trim().equalsIgnoreCase(email);
    }
}
