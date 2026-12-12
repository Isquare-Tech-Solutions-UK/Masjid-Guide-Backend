package com.masjidapp.entity;

import com.masjidapp.contentchange.MasjidContent;
import org.hibernate.annotations.TenantId;
import com.masjidapp.util.crypto.EncryptedStringConverter;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table(name = "masjid_settings")
public class MasjidSettings implements MasjidContent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Owning masjid. Set by Hibernate from the current tenant on insert and
     *  added to every query, so one masjid never sees another's rows. */
    @TenantId
    @Column(name = "masjid_id", nullable = false, updatable = false)
    private UUID masjidId;

    @Column(nullable = false, length = 100)
    private String name;

    /** The charity or association that runs the masjid, e.g. "North West Kent Muslim Association". */
    @Column(length = 150)
    private String organisation;

    @Column(columnDefinition = "TEXT")
    private String about;

    /** Registered charity number, if any (MG Console). */
    @Column(name = "charity_number", length = 40)
    private String charityNumber;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "logo_key")
    private String logoKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Address address = new Address();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Contact contact = new Contact();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Location location = new Location();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Capacity capacity = new Capacity();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Services services = new Services();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Facilities facilities = new Facilities();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Payment payment = new Payment();

    // ── Stripe Connect (MG-223) ──
    /** The masjid's own Stripe account (acct_...), connected to the platform. No keys are kept for it. */
    @Column(name = "stripe_account_id", length = 64)
    private String stripeAccountId;

    /** The account's business name in Stripe, shown on Donations & bank. */
    @Column(name = "stripe_account_name", length = 150)
    private String stripeAccountName;

    /** Stripe lets the account take payments (its own onboarding is finished). */
    @Column(name = "stripe_charges_enabled", nullable = false)
    @Builder.Default
    private boolean stripeChargesEnabled = false;

    /** SHA-256 of the one-time state for Stripe's sign-in page; only this masjid's owner can finish it. */
    @Column(name = "stripe_oauth_state_hash", length = 64)
    private String stripeOauthStateHash;

    @Column(name = "stripe_oauth_state_expires_at")
    private Instant stripeOauthStateExpiresAt;

    // ── Legacy: keys pasted before Stripe Connect ──
    // Kept only so masjids that pasted keys keep taking donations until an
    // owner connects with Stripe; connecting or disconnecting deletes them, and
    // no endpoint accepts new keys.
    // Publishable key is public — served to the mobile app, stored in plain text.
    @Column(name = "stripe_publishable_key")
    private String stripePublishableKey;

    // Secret key — encrypted at rest (AES-256-GCM). Never exposed to any client, never logged.
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "stripe_secret_key_enc")
    private String stripeSecretKey;

    // Webhook signing secret from the charity's own Stripe dashboard — encrypted at rest.
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "stripe_webhook_secret_enc")
    private String stripeWebhookSecret;

    // "test" or "live" — derived from the key prefix, for a sanity check / UI badge.
    @Column(name = "stripe_key_mode", length = 10)
    private String stripeKeyMode;

    @Column(name = "stripe_keys_updated_at")
    private Instant stripeKeysUpdatedAt;

    /** Name of the admin who last saved or removed the Stripe keys. */
    @Column(name = "stripe_keys_updated_by", length = 150)
    private String stripeKeysUpdatedBy;

    // ── App, website & TV ──
    /** Shown under the icon on people's phones; falls back to the masjid name. */
    @Column(name = "app_name", length = 30)
    private String appName;

    /** Buttons, highlights and the current-prayer row in the app. */
    @Column(name = "brand_colour", nullable = false, length = 7)
    @Builder.Default
    private String brandColour = "#077734";

    /** not_started, in_review or live; our team moves it as the app is published. */
    @Column(name = "app_status", nullable = false, length = 20)
    @Builder.Default
    private String appStatus = "not_started";

    @Column(name = "app_store_url", length = 300)
    private String appStoreUrl;

    @Column(name = "play_store_url", length = 300)
    private String playStoreUrl;

    @Column(name = "share_message", length = 500)
    private String shareMessage;

    @Column(name = "website_enabled", nullable = false)
    @Builder.Default
    private boolean websiteEnabled = false;

    @Column(name = "website_look", nullable = false, length = 30)
    @Builder.Default
    private String websiteLook = "classic";

    @Column(name = "website_published_at")
    private Instant websitePublishedAt;

    @Column(name = "website_published_by", length = 150)
    private String websitePublishedBy;

    @Column(name = "website_show_prayer", nullable = false)
    @Builder.Default
    private boolean websiteShowPrayer = true;

    @Column(name = "website_show_events", nullable = false)
    @Builder.Default
    private boolean websiteShowEvents = true;

    @Column(name = "website_show_announcements", nullable = false)
    @Builder.Default
    private boolean websiteShowAnnouncements = true;

    @Column(name = "website_show_donate", nullable = false)
    @Builder.Default
    private boolean websiteShowDonate = true;

    @Column(name = "website_show_about", nullable = false)
    @Builder.Default
    private boolean websiteShowAbout = true;

    @Column(name = "tv_theme", nullable = false, length = 30)
    @Builder.Default
    private String tvTheme = "emerald";

    @Column(name = "tv_show_announcements", nullable = false)
    @Builder.Default
    private boolean tvShowAnnouncements = true;

    @Column(name = "tv_show_events", nullable = false)
    @Builder.Default
    private boolean tvShowEvents = true;

    @Column(name = "tv_show_campaign", nullable = false)
    @Builder.Default
    private boolean tvShowCampaign = true;

    @Column(name = "tv_jumuah_mode", nullable = false)
    @Builder.Default
    private boolean tvJumuahMode = true;

    /** Covers every screen while set and not past {@link #emergencyUntil} (null = until stopped). */
    @Column(name = "emergency_message", length = 120)
    private String emergencyMessage;

    @Column(name = "emergency_started_at")
    private Instant emergencyStartedAt;

    @Column(name = "emergency_until")
    private Instant emergencyUntil;

    @Column(name = "emergency_started_by", length = 150)
    private String emergencyStartedBy;

    // ── Donation options (Donations & bank) ──
    /** Donors may tick a box to cover the processing fee. */
    @Column(name = "donations_cover_fee", nullable = false)
    @Builder.Default
    private boolean donationsCoverFee = true;

    /** Donors may hide their name. */
    @Column(name = "donations_anonymous", nullable = false)
    @Builder.Default
    private boolean donationsAnonymous = true;

    /** Campaigns may list recent donors (first name and initial). */
    @Column(name = "donations_recent_donors", nullable = false)
    @Builder.Default
    private boolean donationsRecentDonors = true;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Address {
        private String line1;
        private String line2;
        private String city;
        @com.masjidapp.validation.UkPostcode
        private String postcode;
        private String country;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Contact {
        @com.masjidapp.validation.UkPhone
        private String phone;
        private String email;
        private String website;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Location {
        private Double latitude;
        private Double longitude;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Capacity {
        private Integer mens;
        private Integer womens;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Services {
        @Builder.Default private Boolean marriageService = false;
        @Builder.Default private Boolean hallRental = false;
        @Builder.Default private Boolean iftarProgram = false;
        @Builder.Default private Boolean counseling = false;
        @Builder.Default private Boolean newMuslimSupport = false;
        @Builder.Default private Boolean funeralService = false;
        @Builder.Default private Boolean hifzClasses = false;
        /** Services the masjid added itself, shown as written. */
        @Builder.Default private java.util.List<String> other = new java.util.ArrayList<>();
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Facilities {
        @Builder.Default private Boolean parking = false;
        @Builder.Default private Boolean womensArea = false;
        @Builder.Default private Boolean shoeRacks = false;
        @Builder.Default private Boolean wuduFacilities = false;
        @Builder.Default private Boolean washroom = false;
        @Builder.Default private Boolean stepFreeAccess = false;
        @Builder.Default private Boolean library = false;
        /** Facilities the masjid added itself, shown as written. */
        @Builder.Default private java.util.List<String> other = new java.util.ArrayList<>();
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Payment {
        private String bankAccountName;
        private String bankName;
        private String bankAccountNumber;
        private String bankSortCode;
    }
}
