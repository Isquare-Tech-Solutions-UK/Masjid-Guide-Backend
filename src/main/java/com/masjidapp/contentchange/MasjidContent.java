package com.masjidapp.contentchange;

import java.util.UUID;

/**
 * An entity the website, TV or app shows. Saving or deleting one marks its
 * masjid's content as changed ({@link ContentChanges}), so every product
 * reloads it at once instead of waiting for its timer.
 * <p>
 * Implement it only on what members see: rows written on every request or by
 * every donation (screens checking in, devices, audit logs, donations) would
 * make every TV reload all the time.
 */
public interface MasjidContent {

    UUID getMasjidId();
}
