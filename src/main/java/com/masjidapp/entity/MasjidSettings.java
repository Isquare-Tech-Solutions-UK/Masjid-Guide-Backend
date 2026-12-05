package com.masjidapp.entity;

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
public class MasjidSettings {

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

    // ── Direct Stripe integration (charity's own standalone account) ──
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
        private String postcode;
        private String country;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Contact {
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
