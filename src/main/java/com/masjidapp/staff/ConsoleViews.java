package com.masjidapp.staff;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.masjidapp.entity.Masjid;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the MG Console reads: one record per screen element (see the console's src/lib/api/console.ts). */
public final class ConsoleViews {

    private ConsoleViews() {
    }

    /** Our timestamps are local date-times in the server's zone; the console gets instants. */
    static Instant at(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toInstant();
    }

    public record StaffMe(UUID id, String fullName, String email, String username, String team) {
    }

    public record Products(boolean app, boolean pages, boolean screens) {
        static Products of(Masjid m) {
            return new Products(m.isProductApp(), m.isProductPages(), m.isProductScreens());
        }
    }

    /** The masjid's first admin, as the list shows them. */
    public record AdminSummary(String fullName, Instant lastLoginAt, Instant firstLoginAt) {
    }

    /**
     * One row of the masjids list.
     *
     * @param lifecycle live, setup (the admin is still setting up) or paused
     */
    public record MasjidRow(UUID id, String slug, String name, String status, String timezone,
                            String city, String country, String address, String plan, Products products,
                            String lifecycle, AdminSummary admin, Instant createdAt) {
    }

    public record Paused(Instant at, String by, String reason) {
    }

    public record AdminLogin(UUID id, String fullName, String role, String email, String mobile, String username,
                             boolean temporaryPassword, Instant passwordSetAt, Instant lastLoginAt) {
    }

    /** @param state done, in_progress or not_yet */
    public record SetupStep(String key, String label, String state, Instant at, boolean optional) {
    }

    public record MasjidDetail(@JsonUnwrapped MasjidRow row, String phone, String email, String postcode,
                               String charityNumber, String logoUrl, String signInUrl, String websiteUrl, String onboardedBy,
                               Instant planSince, String planSetBy, Paused paused, AdminLogin adminLogin,
                               List<SetupStep> setup, Map<String, String> productStates,
                               List<ActivityEntry> recentActivity) {
    }

    public record LoginDetails(String signInUrl, String username, String temporaryPassword, String emailedTo,
                               int validDays) {
    }

    public record OnboardResult(@JsonUnwrapped LoginDetails login, MasjidRow masjid, String adminFullName) {
    }

    public record UsedBy(String name, String city) {
    }

    public record AddressCheck(String slug, boolean available, UsedBy usedBy, List<String> suggestions,
                               String problem) {
    }

    /** @param kind staff, admin or website */
    public record Who(String name, String kind, String team) {
    }

    public record MasjidRef(UUID id, String name) {
    }

    /** @param type onboarding, login, pause_remove, edit or call_request */
    public record ActivityEntry(String id, Instant at, Who who, String what, MasjidRef masjid, String type,
                                String source) {
    }

    /** @param status to_call, onboarded or not_a_fit */
    public record CallRequest(UUID id, Instant startsAt, long minutes, String masjidName, String town,
                              String contactName, String phone, String email, String topics, String status,
                              String handledBy, Instant handledAt, String reason, UUID masjidId,
                              Instant createdAt) {
    }
}
