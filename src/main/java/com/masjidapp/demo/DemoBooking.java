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

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
