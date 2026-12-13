package com.masjidapp.tenant;

import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.MasjidRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out which masjid a request is for and puts it in {@link TenantContext}
 * for the rest of the request.
 * <p>
 * Sources, first match wins:
 * <ol>
 *   <li>The {@code masjid_id} claim of a valid admin token (set as a request
 *       attribute by {@code JwtAuthenticationFilter}). A header or subdomain
 *       naming a different masjid is refused.</li>
 *   <li>The Stripe webhook path {@code /webhooks/stripe/{masjidId}} (legacy keys). The
 *       Stripe Connect webhook {@code /webhooks/stripe/connect} names no masjid:
 *       its controller finds the masjid from the event's account.</li>
 *   <li>The {@code X-Masjid-Id} header: a masjid id or slug. Mobile, TV and
 *       website builds send it.</li>
 *   <li>The host: {@code {slug}.masjidguide.com}.</li>
 *   <li>{@code app.tenancy.default-slug}, if set.</li>
 * </ol>
 * {@code /member/**}, {@code /admin/**} and {@code /webhooks/**} need a masjid;
 * other paths (health, API docs) run with none.
 */
@Slf4j
@RequiredArgsConstructor
public class TenantResolutionFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Masjid-Id";
    /** Request attribute holding the token's masjid claim (a UUID). */
    public static final String JWT_MASJID_ATTRIBUTE = TenantResolutionFilter.class.getName() + ".jwtMasjid";
    /** Request attribute set when a valid token carried no masjid claim (a 1.0 token). */
    public static final String JWT_WITHOUT_MASJID_ATTRIBUTE = TenantResolutionFilter.class.getName() + ".jwtNoMasjid";

    /** Request attribute set for a staff-console token (no masjid). */
    public static final String STAFF_TOKEN_ATTRIBUTE = TenantResolutionFilter.class.getName() + ".staffToken";

    /** The platform's Stripe Connect webhook: the event names the account, and so the masjid. */
    public static final String CONNECT_WEBHOOK_PATH = "/webhooks/stripe/connect";

    private static final Pattern WEBHOOK_PATH = Pattern.compile("^/webhooks/stripe/([0-9a-fA-F-]{36})/?$");

    private final MasjidRepository masjidRepository;
    private final TenancyProperties properties;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String path = request.getServletPath();
        try {
            Resolution resolution = resolve(request, path);
            if (resolution.error() != null) {
                writeError(response, resolution.error());
                return;
            }
            if (resolution.masjid() != null) {
                TenantContext.set(resolution.masjid().getId());
            } else if (needsMasjid(path)) {
                writeError(response, TenantError.MASJID_REQUIRED);
                return;
            }
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private Resolution resolve(HttpServletRequest request, String path) {
        if (request.getAttribute(STAFF_TOKEN_ATTRIBUTE) != null) {
            // Staff tokens are for /staff/** only, never a masjid's own admin pages.
            return path.startsWith("/admin/") ? Resolution.error(TenantError.STAFF_TOKEN_NOT_FOR_MASJID) : Resolution.none();
        }
        if (request.getAttribute(JWT_WITHOUT_MASJID_ATTRIBUTE) != null) {
            return Resolution.error(TenantError.TOKEN_WITHOUT_MASJID);
        }

        // A protected admin request gets its tenant from an authenticated JWT.
        // An expired bearer must reach the console as 401 before tenant lookup.
        if (path.startsWith("/admin/") && needsMasjid(path)
                && request.getAttribute(JWT_MASJID_ATTRIBUTE) == null) {
            return Resolution.error(TenantError.AUTHENTICATION_REQUIRED);
        }

        Optional<Masjid> fromClient = Optional.empty();
        String header = request.getHeader(HEADER);
        if (StringUtils.hasText(header)) {
            fromClient = findByIdOrSlug(header.trim());
            if (fromClient.isEmpty()) {
                return Resolution.error(TenantError.MASJID_NOT_FOUND);
            }
        } else {
            Optional<String> slug = slugFromHost(request.getServerName());
            if (slug.isPresent()) {
                fromClient = masjidRepository.findBySlug(slug.get());
                if (fromClient.isEmpty()) {
                    return Resolution.error(TenantError.MASJID_NOT_FOUND);
                }
            }
        }

        Object claim = request.getAttribute(JWT_MASJID_ATTRIBUTE);
        if (claim instanceof UUID tokenMasjid) {
            if (fromClient.isPresent() && !fromClient.get().getId().equals(tokenMasjid)) {
                return Resolution.error(TenantError.MASJID_MISMATCH);
            }
            return checked(fromClient.isPresent() ? fromClient : masjidRepository.findById(tokenMasjid));
        }

        Matcher webhook = WEBHOOK_PATH.matcher(path);
        if (webhook.matches()) {
            return checked(findByIdOrSlug(webhook.group(1)));
        }

        if (fromClient.isPresent()) {
            return checked(fromClient);
        }

        if (StringUtils.hasText(properties.getDefaultSlug())) {
            return checked(masjidRepository.findBySlug(properties.getDefaultSlug()));
        }
        return Resolution.none();
    }

    private Resolution checked(Optional<Masjid> masjid) {
        if (masjid.isEmpty()) {
            return Resolution.error(TenantError.MASJID_NOT_FOUND);
        }
        if (!masjid.get().isActive()) {
            return Resolution.error(TenantError.MASJID_SUSPENDED);
        }
        return Resolution.of(masjid.get());
    }

    private Optional<Masjid> findByIdOrSlug(String value) {
        try {
            return masjidRepository.findById(UUID.fromString(value));
        } catch (IllegalArgumentException notAUuid) {
            return masjidRepository.findBySlug(value.toLowerCase(Locale.ROOT));
        }
    }

    /** {@code alnoor.masjidguide.com} gives {@code alnoor}; anything else gives nothing. */
    Optional<String> slugFromHost(String host) {
        if (!StringUtils.hasText(host) || !StringUtils.hasText(properties.getBaseDomain())) {
            return Optional.empty();
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        String suffix = "." + properties.getBaseDomain().toLowerCase(Locale.ROOT);
        if (!normalized.endsWith(suffix)) {
            return Optional.empty();
        }
        String label = normalized.substring(0, normalized.length() - suffix.length());
        if (label.isEmpty() || label.contains(".") || properties.getReservedSubdomains().contains(label)) {
            return Optional.empty();
        }
        return Optional.of(label);
    }

    /**
     * Sign-in and password pages work on the shared console
     * (admin.masjidguide.com), where the masjid comes from the admin's account.
     */
    /** A TV pairs before it knows its masjid. */
    private static final String TV_PAIRING_PATH = "/member/tv/pairing";

    private static final java.util.Set<String> ADMIN_PATHS_WITHOUT_MASJID = java.util.Set.of(
            "/admin/auth/login", "/admin/auth/refresh", "/admin/auth/logout",
            "/admin/auth/forgot-password", "/admin/auth/reset-password", "/admin/auth/reset-password/check",
            "/admin/auth/confirm-email", "/admin/auth/invite/renew");

    private static boolean needsMasjid(String path) {
        if (ADMIN_PATHS_WITHOUT_MASJID.contains(path) || path.startsWith(TV_PAIRING_PATH)
                || path.equals(CONNECT_WEBHOOK_PATH)) {
            return false;
        }
        return path.startsWith("/member/") || path.startsWith("/admin/") || path.startsWith("/webhooks/");
    }

    private static void writeError(HttpServletResponse response, TenantError error) throws IOException {
        response.setStatus(error.status);
        response.setContentType("application/json");
        response.getWriter().write(
                "{\"error\":{\"code\":\"" + error.name() + "\",\"message\":\"" + error.message + "\"}}");
    }

    enum TenantError {
        AUTHENTICATION_REQUIRED(401, "Sign in to continue"),
        MASJID_REQUIRED(400, "This request must name a masjid"),
        MASJID_NOT_FOUND(404, "Masjid not found"),
        MASJID_SUSPENDED(403, "This masjid is suspended"),
        MASJID_MISMATCH(403, "The token belongs to a different masjid"),
        TOKEN_WITHOUT_MASJID(401, "Token has no masjid; sign in again"),
        STAFF_TOKEN_NOT_FOR_MASJID(403, "A staff token cannot be used on a masjid's admin pages");

        final int status;
        final String message;

        TenantError(int status, String message) {
            this.status = status;
            this.message = message;
        }
    }

    private record Resolution(Masjid masjid, TenantError error) {
        static Resolution of(Masjid masjid) {
            return new Resolution(masjid, null);
        }

        static Resolution error(TenantError error) {
            return new Resolution(null, error);
        }

        static Resolution none() {
            return new Resolution(null, null);
        }
    }
}
