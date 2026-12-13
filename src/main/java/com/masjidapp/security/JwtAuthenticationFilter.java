package com.masjidapp.security;

import com.masjidapp.tenant.TenantResolutionFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsService userDetailsService;

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {

        // Skip filter for public endpoints
        String requestPath = request.getServletPath();
        if (isPublicEndpoint(requestPath)) {
            filterChain.doFilter(request, response);
            return;
        }

        // Extract JWT from Authorization header
        final String jwt = extractJwtFromRequest(request);

        if (jwt == null) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            // Validate token format and signature
            if (!jwtTokenProvider.validateToken(jwt)) {
                filterChain.doFilter(request, response);
                return;
            }

            // Extract username from token
            final String username = jwtTokenProvider.extractUsername(jwt);

            // If username exists and no authentication in context
            if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                UserDetails userDetails = userDetailsService.loadUserByUsername(username);

                // Validate token against user
                boolean staffToken = jwtTokenProvider.isStaffToken(jwt);
                boolean staffUser = userDetails.getAuthorities().stream()
                        .anyMatch(a -> CustomUserDetailsService.PLATFORM_STAFF_AUTHORITY.equals(a.getAuthority()));

                // A staff token only works for a user who is still platform staff.
                if (jwtTokenProvider.isTokenValid(jwt, userDetails) && (!staffToken || staffUser)) {
                    // The staff role only comes with a staff token, never with a masjid admin token.
                    List<GrantedAuthority> authorities = userDetails.getAuthorities().stream()
                            .filter(a -> staffToken
                                    || !CustomUserDetailsService.PLATFORM_STAFF_AUTHORITY.equals(a.getAuthority()))
                            .map(GrantedAuthority.class::cast)
                            .toList();
                    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                            userDetails,
                            null,
                            authorities
                    );

                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authToken);

                    // Hand the token's masjid to TenantResolutionFilter, which runs next.
                    if (staffToken) {
                        request.setAttribute(TenantResolutionFilter.STAFF_TOKEN_ATTRIBUTE, Boolean.TRUE);
                    } else {
                        jwtTokenProvider.extractMasjidId(jwt).ifPresentOrElse(
                                masjidId -> request.setAttribute(TenantResolutionFilter.JWT_MASJID_ATTRIBUTE, masjidId),
                                () -> request.setAttribute(TenantResolutionFilter.JWT_WITHOUT_MASJID_ATTRIBUTE, Boolean.TRUE));
                    }

                    log.debug("Authenticated user: {}", username);
                }
            }
        } catch (Exception e) {
            log.error("Cannot set user authentication: {}", e.getMessage());
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Extract JWT token from Authorization header
     */
    private String extractJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader(AUTHORIZATION_HEADER);

        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith(BEARER_PREFIX)) {
            return bearerToken.substring(BEARER_PREFIX.length());
        }

        return null;
    }

    /**
     * Check if the request path is a public endpoint
     */
    private boolean isPublicEndpoint(String path) {
        return path.equals("/admin/auth/login") ||
                path.equals("/admin/auth/refresh") ||
                path.equals("/admin/auth/forgot-password") ||
                path.equals("/admin/auth/reset-password") ||
                path.equals("/admin/auth/reset-password/check") ||
                path.equals("/admin/auth/confirm-email") ||
                path.equals("/admin/auth/invite/renew") ||
                path.equals("/staff/auth/login") ||
                path.startsWith("/member/") ||
                path.startsWith("/webhooks/");
    }

}
