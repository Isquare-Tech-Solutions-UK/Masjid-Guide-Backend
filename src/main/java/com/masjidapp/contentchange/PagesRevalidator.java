package com.masjidapp.contentchange;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Expires one masjid's cached website pages (Masjid-Guide-Pages
 * {@code POST /api/revalidate}) so a saved change shows on the next page view.
 * Off unless both {@code app.pages.revalidate-url} and
 * {@code app.pages.revalidate-secret} are set; the website then refreshes on
 * its own five-minute timer. Calls run in the background and a failure is only
 * logged.
 */
@Slf4j
@Component
public class PagesRevalidator {

    static final String SECRET_HEADER = "X-Revalidate-Secret";

    private final String url;
    private final String secret;
    private final RestClient client;
    private final Executor executor;

    @Autowired
    public PagesRevalidator(@Value("${app.pages.revalidate-url:}") String url,
                            @Value("${app.pages.revalidate-secret:}") String secret) {
        this(url, secret, Executors.newVirtualThreadPerTaskExecutor());
    }

    PagesRevalidator(String url, String secret, Executor executor) {
        this.url = url == null ? "" : url.trim();
        this.secret = secret == null ? "" : secret.trim();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
        this.executor = executor;
    }

    public boolean isEnabled() {
        return !url.isEmpty() && !secret.isEmpty();
    }

    public void revalidate(String slug) {
        if (!isEnabled()) return;
        executor.execute(() -> {
            try {
                client.post().uri(url)
                        .header(SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("slug", slug))
                        .retrieve()
                        .toBodilessEntity();
            } catch (RuntimeException ex) {
                log.warn("Website refresh for {} failed: {}", slug, ex.getMessage());
            }
        });
    }
}
