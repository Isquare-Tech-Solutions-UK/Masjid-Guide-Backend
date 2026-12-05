package com.masjidapp.staff;

import com.masjidapp.entity.Masjid;

import java.time.LocalDateTime;
import java.util.UUID;

public record MasjidSummary(UUID id, String slug, String name, String status, String timezone, String plan,
                            LocalDateTime createdAt) {

    static MasjidSummary of(Masjid masjid) {
        return new MasjidSummary(masjid.getId(), masjid.getSlug(), masjid.getName(), masjid.getStatus(),
                masjid.getTimezone(), masjid.getPlan(), masjid.getCreatedAt());
    }
}
