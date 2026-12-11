package com.masjidapp.demo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A 20-minute demo call booked on the product site. Not tied to a masjid: they aren't on the platform yet. */
@Entity
@Table(name = "demo_bookings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DemoBooking {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "starts_at", nullable = false, unique = true)
    private Instant startsAt;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "masjid_name", nullable = false, length = 120)
    private String masjidName;

    @Column(nullable = false, length = 80)
    private String town;

    @Column(length = 40)
    private String phone;

    /** What they'd like to talk about, comma separated. */
    @Column(length = 300)
    private String topics;

    /** to_call, onboarded or not_a_fit (MG Console call requests). */
    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "to_call";

    @Column(name = "handled_by", length = 100)
    private String handledBy;

    @Column(name = "handled_at")
    private Instant handledAt;

    @Column(length = 120)
    private String reason;

    @Column(name = "masjid_id")
    private java.util.UUID masjidId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
