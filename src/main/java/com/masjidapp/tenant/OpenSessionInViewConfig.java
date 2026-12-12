package com.masjidapp.tenant;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Open-session-in-view, as Spring Boot's default, except under /staff/**,
 * /links/** (public links that look up a masjid by slug, then read its rows)
 * and the Stripe Connect webhook (finds the masjid from the event's account).
 * <p>
 * Hibernate fixes a session's masjid when the session opens. A request-wide
 * session opened for a staff request (no masjid) would then be reused by the
 * staff service's root transactions, which need a fresh session to work across
 * masjids. Boot's own interceptor is switched off with spring.jpa.open-in-view=false.
 */
@Configuration
public class OpenSessionInViewConfig implements WebMvcConfigurer {

    private final EntityManagerFactory entityManagerFactory;

    public OpenSessionInViewConfig(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        OpenEntityManagerInViewInterceptor interceptor = new OpenEntityManagerInViewInterceptor();
        interceptor.setEntityManagerFactory(entityManagerFactory);
        registry.addWebRequestInterceptor(interceptor).excludePathPatterns("/staff/**", "/links/**",
                // The Stripe Connect webhook looks up the masjid as root, then works for it.
                TenantResolutionFilter.CONNECT_WEBHOOK_PATH,
                // So does the unscoped 1.0 webhook address.
                TenantResolutionFilter.UNSCOPED_WEBHOOK_PATH, TenantResolutionFilter.UNSCOPED_WEBHOOK_PATH + "/");
    }
}
