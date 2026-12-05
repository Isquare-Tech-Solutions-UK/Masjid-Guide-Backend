package com.masjidapp.staff;

import java.util.UUID;

/**
 * @param adminCreated false when the email already had an admin account, which was linked to the masjid
 */
public record OnboardingResult(MasjidSummary masjid, UUID adminUserId, String adminEmail, boolean adminCreated) {
}
