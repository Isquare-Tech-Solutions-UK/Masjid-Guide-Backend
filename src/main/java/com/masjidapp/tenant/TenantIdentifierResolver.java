package com.masjidapp.tenant;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Tells Hibernate which masjid the current session belongs to. Entities with an
 * {@code @TenantId masjidId} field are then filtered by it on every query and
 * stamped with it on insert.
 */
@Component
public class TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {

    /** Used for root (platform-wide) sessions; Hibernate skips the filter for it. */
    static final UUID ROOT = new UUID(0L, 0L);

    /** Used when no masjid is known. Matches no row, so nothing can leak. */
    static final UUID NONE = new UUID(-1L, -1L);

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        if (TenantContext.isRoot()) {
            return ROOT;
        }
        return TenantContext.currentMasjidId().orElse(NONE);
    }

    @Override
    public boolean isRoot(UUID tenantId) {
        return ROOT.equals(tenantId);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }

    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        hibernateProperties.put("hibernate.tenant_identifier_resolver", this);
    }
}
