package com.masjidapp.repository;

import com.masjidapp.entity.MasjidSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SettingsRepository extends JpaRepository<MasjidSettings, UUID> {

    Optional<MasjidSettings> findByMasjidId(UUID masjidId);

    /** The masjid a connected Stripe account belongs to. Call as root: it looks across masjids. */
    Optional<MasjidSettings> findByStripeAccountId(String stripeAccountId);
}
