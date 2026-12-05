package com.masjidapp.channels;

import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;

/**
 * The link in a masjid's QR code and share message: it opens the App Store on
 * an iPhone and Google Play on Android. Public, since a phone camera sends no keys.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Links", description = "Public links people open from a QR code")
public class AppLinkController {

    private final MasjidRepository masjidRepository;
    private final SettingsRepository settingsRepository;

    @GetMapping("/links/app/{slug}")
    @Operation(summary = "Open the masjid's app in the right store")
    public ResponseEntity<Void> open(@PathVariable String slug,
                                     @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        Optional<MasjidSettings> settings = masjidRepository.findBySlug(slug.toLowerCase(Locale.ROOT))
                .flatMap(m -> TenantContext.runAs(m.getId(), () -> settingsRepository.findByMasjidId(m.getId())));
        String target = settings.map(s -> storeFor(s, userAgent)).orElse(null);
        if (target == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(target)).build();
    }

    static String storeFor(MasjidSettings s, String userAgent) {
        String ua = userAgent == null ? "" : userAgent.toLowerCase(Locale.ROOT);
        boolean apple = ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod") || ua.contains("macintosh");
        boolean android = ua.contains("android");
        if (apple && s.getAppStoreUrl() != null) return s.getAppStoreUrl();
        if (android && s.getPlayStoreUrl() != null) return s.getPlayStoreUrl();
        return s.getAppStoreUrl() != null ? s.getAppStoreUrl() : s.getPlayStoreUrl();
    }
}
