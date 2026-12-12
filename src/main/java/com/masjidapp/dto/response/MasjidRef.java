package com.masjidapp.dto.response;

import com.masjidapp.tenant.CurrentMasjid;
import com.masjidapp.entity.Masjid;

import java.util.UUID;

/** The masjid an admin session is for, so the console can show it. */
public record MasjidRef(UUID id, String slug, String name, String timezone) {

    public static MasjidRef of(Masjid masjid) {
        return new MasjidRef(masjid.getId(), masjid.getSlug(), masjid.getName(),
                CurrentMasjid.zoneOf(masjid).getId());
    }
}
