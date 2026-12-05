package com.masjidapp.push;

import com.masjidapp.entity.Announcement;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Which installs opened which announcement. Native queries: row-level security
 * keeps them to the current masjid.
 */
public interface AnnouncementReadRepository extends Repository<Announcement, UUID> {

    /** Records an open; a second open from the same install changes nothing. */
    @Modifying
    @Query(value = """
            INSERT INTO announcement_reads (masjid_id, announcement_id, installation_id)
            VALUES (:masjidId, :announcementId, :installationId)
            ON CONFLICT (announcement_id, installation_id) DO NOTHING
            """, nativeQuery = true)
    int recordOpen(@Param("masjidId") UUID masjidId,
                   @Param("announcementId") UUID announcementId,
                   @Param("installationId") String installationId);

    /** Rows of [announcement id, number of installs that opened it]. */
    @Query(value = """
            SELECT announcement_id, count(*) FROM announcement_reads
            WHERE announcement_id IN (:ids)
            GROUP BY announcement_id
            """, nativeQuery = true)
    List<Object[]> countByAnnouncement(@Param("ids") Collection<UUID> ids);
}
