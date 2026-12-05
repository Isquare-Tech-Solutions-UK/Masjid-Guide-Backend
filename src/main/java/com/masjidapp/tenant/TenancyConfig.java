package com.masjidapp.tenant;

import com.masjidapp.repository.MasjidRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(TenancyProperties.class)
public class TenancyConfig {

    @Bean
    public TenantResolutionFilter tenantResolutionFilter(MasjidRepository masjidRepository,
                                                         TenancyProperties properties) {
        return new TenantResolutionFilter(masjidRepository, properties);
    }

    /** The filter runs inside the security chain (see SecurityConfig), not as a plain servlet filter. */
    @Bean
    public FilterRegistrationBean<TenantResolutionFilter> tenantResolutionFilterRegistration(
            TenantResolutionFilter filter) {
        FilterRegistrationBean<TenantResolutionFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
