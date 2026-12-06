package com.masjidapp.demo;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DemoBookingRepository extends JpaRepository<DemoBooking, UUID> {

    List<DemoBooking> findByStartsAtBetween(Instant from, Instant to);

    boolean existsByStartsAt(Instant startsAt);
}
