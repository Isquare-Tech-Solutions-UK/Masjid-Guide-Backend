package com.masjidapp.config;

import com.masjidapp.security.JwtAuthenticationFilter;
import com.masjidapp.security.MemberApiKeyFilter;
import com.masjidapp.tenant.TenantResolutionFilter;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final UserDetailsService userDetailsService;
    private final MemberApiKeyFilter memberApiKeyFilter;
    private final TenantResolutionFilter tenantResolutionFilter;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {
                })
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Public endpoints - no authentication required
                        .requestMatchers(
                                "/admin/auth/login",
                                "/admin/auth/refresh",
                                "/admin/auth/logout",
                                "/admin/auth/forgot-password",
                                "/admin/auth/reset-password",
                                "/admin/auth/reset-password/check",
                                "/admin/auth/confirm-email",
                                "/admin/auth/invite/renew",
                                "/staff/auth/login",
                                "/actuator/health",
                                // Swagger UI & OpenAPI docs
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/v3/api-docs",
                                "/api-docs/**",
                                "/api-docs")
                        .permitAll()

                        // Member endpoints - API Key authentication (handled by MemberApiKeyFilter)
                        .requestMatchers("/member/**").permitAll()

                        // Webhook endpoints - authenticated by Stripe signature (see StripeWebhookController), not JWT
                        .requestMatchers("/webhooks/**").permitAll()

                        // Product site: book a demo and local business interest (PublicDemoController, PublicLocalBusinessController)
                        .requestMatchers("/public/**").permitAll()

                        // Public links opened from a QR code (see AppLinkController)
                        .requestMatchers("/links/**").permitAll()

                        // Staff console: iSquare staff with a staff token (see JwtAuthenticationFilter)
                        .requestMatchers("/staff/**").hasRole("PLATFORM_STAFF")

                        // All other admin endpoints require JWT authentication
                        .requestMatchers("/admin/**").authenticated()

                        // Any other request
                        .anyRequest().authenticated())
                .authenticationProvider(authenticationProvider())
                // First enforce API key for /member/** paths
                .addFilterBefore(memberApiKeyFilter, UsernamePasswordAuthenticationFilter.class)
                // Then handle JWT auth for /admin/** paths
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                // Then pick the masjid (needs the token's masjid claim from the JWT filter)
                .addFilterAfter(tenantResolutionFilter, JwtAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType("application/json");
                            response.getWriter()
                                    .write("{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"Unauthorized\"}}");
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/json");
                            response.getWriter()
                                    .write("{\"error\":{\"code\":\"FORBIDDEN\",\"message\":\"Access Denied\"}}");
                        }));

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${cors.allowed-origins}") String allowedOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        // The API lives on its own subdomain for masjid-app, so calls from that
        // frontend are cross-origin and CORS applies. The list is set per stack
        // with CORS_ALLOWED_ORIGINS (comma-separated, wildcard patterns such as
        // https://*.vercel.app allowed); the default in application.yml is the
        // list that used to be hardcoded here.
        configuration.setAllowedOriginPatterns(Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(List.of("*"));
        // Allowed headers cover the inbound direction; this makes the id the
        // server actually used readable by the browser on cross-origin calls.
        configuration.setExposedHeaders(List.of(RequestIdFilter.REQUEST_ID_HEADER));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

}
