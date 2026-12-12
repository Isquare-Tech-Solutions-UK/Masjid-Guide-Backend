package com.masjidapp.repository;

import com.masjidapp.entity.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    /** This masjid's latest entry of one kind about one record (the tenant filter limits it to the masjid). */
    java.util.Optional<AuditLog> findFirstByEntityIdAndActionOrderByCreatedAtDesc(UUID entityId, String action);
}


