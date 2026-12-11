package com.masjidapp.contentchange;

import com.masjidapp.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Tells every product that a masjid's content changed, once its transaction
 * has committed:
 * <ul>
 *   <li><b>TV</b> - the masjid's content version goes up; screens read it on
 *       their 10-second check-in and reload when it differs.</li>
 *   <li><b>Website</b> - {@link PagesRevalidator} expires the masjid's cached
 *       pages.</li>
 * </ul>
 * Several saves in one transaction count as one change. A failure here is
 * logged and never fails the save: the products' timers still catch up.
 */
@Slf4j
@Component
public class ContentChanges {

    private static final String BUMP = """
            INSERT INTO masjid_content_changes (masjid_id) VALUES (?)
            ON CONFLICT (masjid_id) DO UPDATE
            SET version = masjid_content_changes.version + 1, changed_at = now()
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate newTransaction;
    private final PagesRevalidator pages;

    public ContentChanges(JdbcTemplate jdbc, PlatformTransactionManager transactionManager, PagesRevalidator pages) {
        this.jdbc = jdbc;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.pages = pages;
    }

    /** Marks {@code masjidId}'s content as changed when the current transaction commits (now, if there is none). */
    public void changed(UUID masjidId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish(masjidId);
            return;
        }
        for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
            if (s instanceof Pending pending) {
                pending.masjidIds.add(masjidId);
                return;
            }
        }
        Pending pending = new Pending();
        pending.masjidIds.add(masjidId);
        TransactionSynchronizationManager.registerSynchronization(pending);
    }

    /** The masjid's content version: 0 until something has changed. */
    public long version(UUID masjidId) {
        try {
            Long v = jdbc.queryForObject("SELECT version FROM masjid_content_changes WHERE masjid_id = ?", Long.class, masjidId);
            return v == null ? 0 : v;
        } catch (EmptyResultDataAccessException ex) {
            return 0;
        }
    }

    private void publish(UUID masjidId) {
        try {
            String slug = TenantContext.runAs(masjidId, () -> newTransaction.execute(status -> {
                jdbc.update(BUMP, masjidId);
                return jdbc.queryForList("SELECT slug FROM masjids WHERE id = ?", String.class, masjidId)
                        .stream().findFirst().orElse(null);
            }));
            if (slug != null) pages.revalidate(slug);
        } catch (RuntimeException ex) {
            log.warn("Couldn't mark content changed for masjid {}: {}", masjidId, ex.getMessage());
        }
    }

    /** The masjids changed in one transaction, published after it commits. */
    private final class Pending implements TransactionSynchronization {

        private final Set<UUID> masjidIds = new LinkedHashSet<>();

        @Override
        public void afterCommit() {
            masjidIds.forEach(ContentChanges.this::publish);
        }
    }
}
