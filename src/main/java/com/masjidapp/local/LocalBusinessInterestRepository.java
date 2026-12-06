package com.masjidapp.local;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface LocalBusinessInterestRepository extends JpaRepository<LocalBusinessInterest, UUID> {
}
