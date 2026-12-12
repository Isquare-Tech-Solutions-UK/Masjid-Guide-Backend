package com.masjidapp.repository;

import com.masjidapp.entity.AdminMasjidMembership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AdminMasjidMembershipRepository extends JpaRepository<AdminMasjidMembership, UUID> {

    boolean existsByAdminUserIdAndMasjidId(UUID adminUserId, UUID masjidId);

    List<AdminMasjidMembership> findByMasjidIdOrderByCreatedAtAsc(UUID masjidId);

    java.util.Optional<AdminMasjidMembership> findByAdminUserIdAndMasjidId(UUID adminUserId, UUID masjidId);

    List<AdminMasjidMembership> findByAdminUserId(UUID adminUserId);

    long countByMasjidIdAndRole(UUID masjidId, com.masjidapp.entity.MasjidRole role);

    boolean existsByMasjidIdAndRole(UUID masjidId, com.masjidapp.entity.MasjidRole role);
}
