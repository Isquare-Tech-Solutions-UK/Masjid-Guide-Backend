package com.masjidapp.tenant;

import com.masjidapp.entity.Masjid;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.MasjidRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.UUID;

/** The masjid the current request or job is working for. */
@Component
@RequiredArgsConstructor
public class CurrentMasjid {

    private static final ZoneId FALLBACK_ZONE = ZoneId.of("Europe/London");

    private final MasjidRepository masjidRepository;

    public UUID id() {
        return TenantContext.requireMasjidId();
    }

    public Masjid get() {
        return masjidRepository.findById(id())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
    }

    /** The masjid's own time zone, for "this month", "today" and scheduled sends. */
    public ZoneId zone() {
        return zoneOf(get());
    }

    public static ZoneId zoneOf(Masjid masjid) {
        try {
            return ZoneId.of(masjid.getTimezone());
        } catch (DateTimeException | NullPointerException ex) {
            return FALLBACK_ZONE;
        }
    }
}
