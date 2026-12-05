package com.masjidapp.repository;

import com.masjidapp.entity.Masjid;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MasjidRepository extends JpaRepository<Masjid, UUID> {

    Optional<Masjid> findBySlug(String slug);

    List<Masjid> findByStatus(String status);
}
