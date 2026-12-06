package com.masjidapp.demo.live;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** masjidguide.com "Live demo" (01.09) and the admin's demo banner (01.10). Public. */
@RestController
@RequestMapping("/public/demo/live")
@RequiredArgsConstructor
@EnableConfigurationProperties(LiveDemoProperties.class)
@Tag(name = "Public live demo", description = "The shared demo login and when it resets")
public class PublicLiveDemoController {

    private final LiveDemoProperties properties;
    private final LiveDemoService service;

    /** When the demo is off, only {@code enabled: false}. */
    public record LiveDemo(boolean enabled, String adminUrl, String email, String password, String websiteUrl,
                           Integer resetHours, Instant nextResetAt) {
    }

    @Operation(summary = "The live demo login", description = "The shared sign-in for the sample masjid and the next reset time.")
    @GetMapping
    public ResponseEntity<ApiResponse<LiveDemo>> live() {
        if (!properties.enabled()) {
            return ResponseEntity.ok(ApiResponse.success(new LiveDemo(false, null, null, null, null, null, null)));
        }
        return ResponseEntity.ok(ApiResponse.success(new LiveDemo(true, properties.adminUrl(), properties.email(),
                properties.password(), properties.websiteUrl(), properties.resetHours(), service.nextReset())));
    }
}
