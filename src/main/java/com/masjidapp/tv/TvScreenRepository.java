package com.masjidapp.tv;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TvScreenRepository extends JpaRepository<TvScreen, UUID> {

    List<TvScreen> findAllByOrderByPairedAtAsc();

    Optional<TvScreen> findByTokenHash(String tokenHash);
}
