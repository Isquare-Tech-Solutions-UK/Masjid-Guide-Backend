package com.masjidapp.tenant;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

/**
 * {@code app.tenancy.*} settings.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.tenancy")
public class TenancyProperties {

    /** Masjid subdomains live under this domain: {@code {slug}.masjidguide.com}. */
    private String baseDomain = "masjidguide.com";

    /**
     * Masjid used when a request names none (no token, header or masjid
     * subdomain). Empty means such requests are refused. Set it to keep a
     * single-masjid client, such as a 1.0 app build, working.
     */
    private String defaultSlug = "";

    /** Subdomains of the base domain that are not masjids. */
    private Set<String> reservedSubdomains = Set.of(
            "www", "api", "app", "admin", "console", "mail", "staging", "dev", "status", "docs");
}
