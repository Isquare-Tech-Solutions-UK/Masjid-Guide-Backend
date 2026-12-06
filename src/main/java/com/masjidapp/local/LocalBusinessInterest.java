package com.masjidapp.local;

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

/** A local business that wants to hear when the Local tab opens near its masjid. */
@Entity
@Table(name = "local_business_interest")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LocalBusinessInterest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "business_name", nullable = false, length = 120)
    private String businessName;

    @Column(nullable = false, length = 160)
    private String email;

    @Column(name = "nearest_masjid", nullable = false, length = 120)
    private String nearestMasjid;

    @Column(name = "what_they_do", length = 160)
    private String whatTheyDo;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
