package com.masjidapp.tenant;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Open-session-in-view, as Spring Boot's default, except under /staff/** and
 * /links/** (public links that look up a masjid by slug, then read its rows).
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
        registry.addWebRequestInterceptor(interceptor).excludePathPatterns("/staff/**", "/links/**");
    }
}
