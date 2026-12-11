package com.masjidapp.contentchange;

import com.masjidapp.entity.Masjid;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.stereotype.Component;

/**
 * The one hook for "something members see was saved": every insert, update
 * and delete of a {@link MasjidContent} entity is reported to
 * {@link ContentChanges}, whichever service or console made it. Bulk JPQL
 * updates bypass Hibernate events, so they are not reported; the products'
 * own timers still pick those up.
 */
@Component
@RequiredArgsConstructor
public class ContentChangeListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    private final EntityManagerFactory entityManagerFactory;
    private final ContentChanges contentChanges;

    @PostConstruct
    void register() {
        EventListenerRegistry registry = entityManagerFactory.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry().getService(EventListenerRegistry.class);
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        report(event.getEntity());
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        report(event.getEntity());
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        // A deleted masjid has nothing left to refresh.
        if (!(event.getEntity() instanceof Masjid)) report(event.getEntity());
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    private void report(Object entity) {
        if (entity instanceof MasjidContent content && content.getMasjidId() != null) {
            contentChanges.changed(content.getMasjidId());
        }
    }
}
