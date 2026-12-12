package com.masjidapp.staff;

import com.masjidapp.onboarding.SetupSteps;
import com.masjidapp.validation.UkFormats;
import com.masjidapp.demo.DemoBooking;
import com.masjidapp.demo.DemoBookingRepository;
import com.masjidapp.demo.live.LiveDemoProperties;
import com.masjidapp.email.BrandedEmail;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.AppMetaData;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.ConflictException;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.AppMetaDataRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.RefreshTokenRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.service.SettingsService;
import com.masjidapp.staff.ConsoleRequests.AdminInput;
import com.masjidapp.staff.ConsoleRequests.Details;
import com.masjidapp.staff.ConsoleRequests.Onboard;
import com.masjidapp.staff.ConsoleRequests.ProductsInput;
import com.masjidapp.staff.ConsoleViews.AddressCheck;
import com.masjidapp.staff.ConsoleViews.AdminLogin;
import com.masjidapp.staff.ConsoleViews.AdminSummary;
import com.masjidapp.staff.ConsoleViews.LoginDetails;
import com.masjidapp.staff.ConsoleViews.MasjidDetail;
import com.masjidapp.staff.ConsoleViews.MasjidRow;
import com.masjidapp.staff.ConsoleViews.OnboardResult;
import com.masjidapp.staff.ConsoleViews.Paused;
import com.masjidapp.staff.ConsoleViews.Products;
import com.masjidapp.staff.ConsoleViews.SetupStep;
import com.masjidapp.staff.ConsoleViews.UsedBy;
import com.masjidapp.tenant.TenancyProperties;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.masjidapp.staff.ConsoleActivity.EDIT;
import static com.masjidapp.staff.ConsoleActivity.LOGIN;
import static com.masjidapp.staff.ConsoleActivity.ONBOARDING;
import static com.masjidapp.staff.ConsoleActivity.PAUSE_REMOVE;
import static com.masjidapp.staff.ConsoleViews.at;

/**
 * The MG Console's masjids: list, details, onboarding with a username and a
 * temporary password, the admin's login, pause and remove, and plan changes.
 * Everything is platform-wide, so it runs as root, one transaction per action.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsoleService {

    static final Set<String> PLANS = Set.of("free", "starter", "pro");
    /** How long a temporary password works. */
    static final int TEMP_PASSWORD_DAYS = 7;
    static final Pattern SLUG = Pattern.compile("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    static final Pattern USERNAME = Pattern.compile("^[a-z0-9]+(\\.[a-z0-9]+)*$");
    private static final List<String> WORDS = List.of("Noor", "Kite", "Cedar", "Amber", "River", "Falcon", "Olive",
            "Maple", "Harbor", "Lantern", "Meadow", "Pebble", "Summit", "Willow", "Saffron", "Orchid", "Comet", "Garden");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MasjidRepository masjidRepository;
    private final SettingsRepository settingsRepository;
    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final AppMetaDataRepository appMetaDataRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final DemoBookingRepository demoBookingRepository;
    private final SettingsService settingsService;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final TenancyProperties tenancyProperties;
    private final LiveDemoProperties liveDemoProperties;
    private final TransactionTemplate transactionTemplate;
    private final NamedParameterJdbcTemplate jdbc;
    private final ConsoleActivity activity;

    /** Where admins sign in: the shared console; a {slug} in it is replaced. */
    @Value("${app.links.console-url:https://admin.masjidguide.com}")
    private String consoleUrlTemplate;

    @Value("${app.links.website-domain:masjidguide.com}")
    private String websiteDomain;

    /**
     * Off for the launch: every product is free on every plan, so the Free plan
     * keeps the Application too. Turn on when plans are priced.
     */
    @Value("${app.pricing.enabled:false}")
    private boolean pricingEnabled;

    /** Who did it, as the console shows it. */
    record Actor(AdminUser staff, String ip, String userAgent) {
        String name() {
            return staff == null ? "Masjid Guide" : staff.getFullName();
        }
    }

    // ---------------------------------------------------------------- reading

    public List<MasjidRow> list() {
        return rows(null);
    }

    public MasjidDetail detail(UUID masjidId) {
        return TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            Masjid m = masjid(masjidId);
            MasjidSettings s = settingsRepository.findByMasjidId(masjidId).orElse(null);
            AdminUser admin = firstAdmin(masjidId);
            MasjidRow row = rows(masjidId).stream().findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
            MapSqlParameterSource p = new MapSqlParameterSource("m", masjidId);
            Instant prayerAt = jdbc.query("SELECT min(created_at) AS at FROM prayer_times WHERE masjid_id = :m", p,
                    rs -> rs.next() ? instant(rs, "at") : null);
            Instant screenAt = jdbc.query("SELECT min(paired_at) AS at FROM tv_screens WHERE masjid_id = :m", p,
                    rs -> rs.next() ? instant(rs, "at") : null);

            // The shared step list (SetupSteps), with each step's state for this masjid.
            List<SetupStep> setup = new ArrayList<>();
            boolean ownPassword = admin != null && !admin.isMustChangePassword() && admin.getPasswordSetAt() != null;
            int wizardStep = admin == null ? 0 : admin.getOnboardingStep();
            boolean wizardDone = admin != null && AdminUser.ONBOARDING_DONE.equals(admin.getOnboardingStatus());
            boolean details = wizardDone || wizardStep > 1
                    || (s != null && (StringUtils.hasText(s.getAbout()) || StringUtils.hasText(s.getLogoUrl())));
            boolean donations = s != null && com.masjidapp.dto.response.MemberMasjidInfoResponse.donationsEnabled(s);
            String appStatus = s == null ? "not_started" : s.getAppStatus();
            boolean appLive = "live".equals(appStatus);
            boolean pagesLive = s != null && s.isWebsiteEnabled();
            boolean screensLive = screenAt != null;
            boolean hasApp = m.isProductApp();
            boolean hasPages = m.isProductPages() || pagesLive;
            boolean hasScreens = m.isProductScreens() || screensLive;
            int products = (hasApp ? 1 : 0) + (hasPages ? 1 : 0) + (hasScreens ? 1 : 0);
            int live = (hasApp && appLive ? 1 : 0) + (hasPages && pagesLive ? 1 : 0) + (hasScreens && screensLive ? 1 : 0);
            for (SetupSteps.Step step : SetupSteps.all(hasApp, hasPages, hasScreens)) {
                switch (step.key()) {
                    case SetupSteps.PASSWORD -> setup.add(new SetupStep(step.key(), step.label(),
                            ownPassword ? "done" : admin != null && admin.getFirstLoginAt() != null ? "in_progress" : "not_yet",
                            ownPassword ? at(admin.getPasswordSetAt()) : null, step.optional()));
                    case SetupSteps.DETAILS -> setup.add(new SetupStep(step.key(), step.label(), details ? "done" : "not_yet",
                            details && s != null ? at(s.getUpdatedAt()) : null, step.optional()));
                    case SetupSteps.PRAYER -> setup.add(new SetupStep(step.key(), step.label(),
                            prayerAt != null ? "done" : "not_yet", prayerAt, step.optional()));
                    case SetupSteps.DONATIONS -> setup.add(new SetupStep(step.key(), step.label(),
                            donations ? "done" : "not_yet", donations ? s.getStripeKeysUpdatedAt() : null, step.optional()));
                    default -> setup.add(new SetupStep(step.key(), step.label(),
                            products > 0 && live == products ? "done" : live > 0 || wizardDone || wizardStep > 4 ? "in_progress" : "not_yet",
                            hasPages && pagesLive ? s.getWebsitePublishedAt() : screenAt, step.optional()));
                }
            }

            Map<String, String> productStates = new LinkedHashMap<>();
            productStates.put("app", productState(m, hasApp, appLive));
            productStates.put("pages", productState(m, hasPages, pagesLive));
            productStates.put("screens", productState(m, hasScreens, screensLive));

            AdminLogin login = admin == null ? null : new AdminLogin(admin.getId(), admin.getFullName(),
                    admin.getRoleTitle(), admin.getEmail(), admin.getMobile(), admin.getUsername(),
                    admin.isMustChangePassword(), at(admin.getPasswordSetAt()), at(admin.getLastLoginAt()));
            Paused paused = Masjid.STATUS_SUSPENDED.equals(m.getStatus())
                    ? new Paused(at(m.getPausedAt() != null ? m.getPausedAt() : m.getUpdatedAt()), m.getPausedBy(),
                    m.getPausedReason())
                    : null;
            MasjidSettings.Address address = s == null ? null : s.getAddress();
            MasjidSettings.Contact contact = s == null ? null : s.getContact();
            return new MasjidDetail(row,
                    contact == null ? null : contact.getPhone(),
                    contact == null ? null : contact.getEmail(),
                    address == null ? null : address.getPostcode(),
                    s == null ? null : s.getCharityNumber(),
                    s == null ? null : s.getLogoUrl(),
                    signInUrl(m), websiteUrl(m), m.getOnboardedBy(),
                    at(m.getPlanSince() != null ? m.getPlanSince() : m.getCreatedAt()), m.getPlanSetBy(),
                    paused, login, setup, productStates,
                    activity.entries(masjidId).stream().limit(5).toList());
        }));
    }

    public AddressCheck checkAddress(String raw) {
        String slug = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        String problem = slugProblem(slug);
        if (problem != null) {
            return new AddressCheck(slug, false, null, List.of(), problem);
        }
        return TenantContext.runAsRoot(() -> {
            Masjid taken = masjidRepository.findBySlug(slug).orElse(null);
            if (taken == null) {
                return new AddressCheck(slug, true, null, List.of(), null);
            }
            String city = settingsRepository.findByMasjidId(taken.getId())
                    .map(MasjidSettings::getAddress).map(MasjidSettings.Address::getCity).orElse(null);
            List<String> suggestions = new ArrayList<>();
            for (String candidate : List.of(slug + "-masjid", slug + "-centre", slug + "-2", slug + "-3")) {
                if (suggestions.size() < 3 && slugProblem(candidate) == null
                        && masjidRepository.findBySlug(candidate).isEmpty()) {
                    suggestions.add(candidate);
                }
            }
            return new AddressCheck(slug, false, new UsedBy(taken.getName(), city), suggestions, null);
        });
    }

    // ---------------------------------------------------------------- onboarding

    public OnboardResult onboard(Onboard request, Actor actor) {
        Details d = request.details();
        AdminInput a = request.admin();
        if (d == null || a == null) {
            throw new IllegalArgumentException("Masjid details and the admin's login are required");
        }
        String slug = request.slug().trim().toLowerCase(Locale.ROOT);
        String problem = slugProblem(slug);
        if (problem != null) {
            throw MARequestException.forField("slug", problem);
        }
        String plan = plan(request.plan());
        Products products = products(plan, request.products(), pricingEnabled);
        String username = a.username().trim().toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(username).matches()) {
            throw MARequestException.forField("username", "Use lower-case letters and numbers, with dots between words");
        }
        String email = a.email().trim().toLowerCase(Locale.ROOT);
        String password = a.temporaryPassword();

        record Created(Masjid masjid, AdminUser admin) {
        }
        Created created = TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            if (masjidRepository.findBySlug(slug).isPresent()) {
                throw new ConflictException("The address '" + slug + "' is already taken");
            }
            if (adminUserRepository.existsByUsername(username)) {
                throw MARequestException.forField("username", "That username is taken. Pick another one.");
            }
            if (adminUserRepository.findByEmail(email).isPresent()) {
                throw MARequestException.forField("email",
                        "This email already has a Masjid Guide login. Use another email for this masjid.");
            }
            LocalDateTime now = LocalDateTime.now();
            Masjid masjid = masjidRepository.save(Masjid.builder()
                    .slug(slug)
                    .name(d.name().trim())
                    .timezone(StringUtils.hasText(request.timezone()) ? request.timezone().trim() : "Europe/London")
                    .plan(plan)
                    .productApp(products.app())
                    .productPages(products.pages())
                    .productScreens(products.screens())
                    .planSince(now)
                    .planSetBy(actor.name())
                    .onboardedBy(actor.name())
                    .build());
            UUID masjidId = masjid.getId();

            MasjidSettings settings = MasjidSettings.builder().masjidId(masjidId).name(masjid.getName()).build();
            applyDetails(settings, d);
            settingsRepository.save(settings);
            for (String cause : StaffService.DEFAULT_DONATION_CAUSES) {
                appMetaDataRepository.save(AppMetaData.builder()
                        .masjidId(masjidId).moduleName("campaign_module").value(cause).build());
            }

            AdminUser admin = adminUserRepository.save(AdminUser.builder()
                    .email(email)
                    .username(username)
                    .fullName(a.fullName().trim())
                    .roleTitle(blankToNull(a.role()))
                    .mobile(UkFormats.normalizePhone(a.mobile()))
                    .passwordHash(passwordEncoder.encode(password))
                    .mustChangePassword(true)
                    .tempPasswordExpiresAt(now.plusDays(TEMP_PASSWORD_DAYS))
                    // Their first sign-in walks them through the 4 checks (MG Dashboard 13).
                    .onboardingStatus(AdminUser.ONBOARDING_PENDING)
                    .build());
            membershipRepository.save(AdminMasjidMembership.builder()
                    .adminUserId(admin.getId())
                    .masjidId(masjidId)
                    .invitedBy(actor.staff() == null ? null : actor.staff().getId())
                    .build());

            if (request.callRequestId() != null) {
                demoBookingRepository.findById(request.callRequestId()).ifPresent(booking -> {
                    booking.setStatus("onboarded");
                    booking.setMasjidId(masjidId);
                    booking.setHandledBy(actor.name());
                    booking.setHandledAt(Instant.now());
                    demoBookingRepository.save(booking);
                });
            }

            Map<String, Object> values = new LinkedHashMap<>();
            values.put("slug", slug);
            values.put("name", masjid.getName());
            values.put("plan", plan);
            values.put("adminUserId", admin.getId());
            activity.record(masjidId, actor.staff(), "CREATE", ONBOARDING,
                    request.emailLoginDetails() ? "Created the masjid and emailed the login details" : "Created the masjid",
                    null, values, actor.ip(), actor.userAgent());
            return new Created(masjid, admin);
        }));

        // After the commit, so a failed onboarding never sends a login.
        String emailedTo = null;
        if (request.emailLoginDetails()) {
            sendLogin(created.masjid(), created.admin(), password);
            emailedTo = created.admin().getEmail();
        }
        log.info("Masjid onboarded from the console: slug={}, plan={}", slug, plan);
        MasjidRow row = rows(created.masjid().getId()).get(0);
        return new OnboardResult(new LoginDetails(signInUrl(created.masjid()), username, password, emailedTo,
                TEMP_PASSWORD_DAYS), row, created.admin().getFullName());
    }

    // ---------------------------------------------------------------- changes

    public MasjidDetail update(UUID masjidId, Details d, Actor actor) {
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status -> {
            Masjid masjid = masjid(masjidId);
            MasjidSettings settings = settingsRepository.findByMasjidId(masjidId)
                    .orElseGet(() -> MasjidSettings.builder().masjidId(masjidId).build());
            String oldName = masjid.getName();
            masjid.setName(d.name().trim());
            masjidRepository.save(masjid);
            settings.setName(masjid.getName());
            applyDetails(settings, d);
            settingsRepository.save(settings);
            activity.record(masjidId, actor.staff(), "UPDATE", EDIT,
                    oldName.equals(masjid.getName()) ? "Edited the masjid details"
                            : "Renamed the masjid from " + oldName + " and edited its details",
                    Map.of("name", oldName), Map.of("name", masjid.getName()), actor.ip(), actor.userAgent());
        }));
        return detail(masjidId);
    }

    public void uploadLogo(UUID masjidId, MultipartFile file, Actor actor) {
        TenantContext.runAsRoot(() -> masjid(masjidId));
        TenantContext.runAs(masjidId, () -> {
            settingsService.updateLogo(file);
        });
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status ->
                activity.record(masjidId, actor.staff(), "UPDATE", EDIT, "Changed the logo", null, null,
                        actor.ip(), actor.userAgent())));
    }

    /** A new temporary password for the masjid's admin; their old password stops working. */
    public LoginDetails resetPassword(UUID masjidId, Actor actor) {
        String password = temporaryPassword();
        record Reset(Masjid masjid, AdminUser admin) {
        }
        Reset reset = TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            Masjid masjid = masjid(masjidId);
            AdminUser admin = firstAdmin(masjidId);
            if (admin == null) {
                throw new ResourceNotFoundException("This masjid has no admin login yet");
            }
            LocalDateTime now = LocalDateTime.now();
            admin.setPasswordHash(passwordEncoder.encode(password));
            admin.setMustChangePassword(true);
            admin.setTempPasswordExpiresAt(now.plusDays(TEMP_PASSWORD_DAYS));
            admin.setFailedLoginAttempts(0);
            admin.setLockedUntil(null);
            adminUserRepository.save(admin);
            refreshTokenRepository.revokeAllTokensByUserId(admin.getId(), now);
            activity.record(masjidId, actor.staff(), "RESET_PASSWORD", LOGIN,
                    "Reset " + admin.getFullName() + "’s password", null, Map.of("adminUserId", admin.getId()),
                    actor.ip(), actor.userAgent());
            return new Reset(masjid, admin);
        }));
        log.info("Admin password reset from the console: masjid={}", masjidId);
        return new LoginDetails(signInUrl(reset.masjid()), reset.admin().getUsername(), password, null,
                TEMP_PASSWORD_DAYS);
    }

    /** Emails the login to the admin. The password must be their current temporary one. */
    public void emailLogin(UUID masjidId, String temporaryPassword, Actor actor) {
        record Target(Masjid masjid, AdminUser admin) {
        }
        Target target = TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            Masjid masjid = masjid(masjidId);
            AdminUser admin = firstAdmin(masjidId);
            if (admin == null || !admin.isMustChangePassword()
                    || !passwordEncoder.matches(temporaryPassword, admin.getPasswordHash())) {
                throw MARequestException.forField("temporaryPassword",
                        "That isn’t the admin’s current temporary password. Reset it to make a new one.");
            }
            activity.record(masjidId, actor.staff(), "EMAIL_LOGIN", LOGIN,
                    "Emailed the login details to " + admin.getEmail(), null, null, actor.ip(), actor.userAgent());
            return new Target(masjid, admin);
        }));
        sendLogin(target.masjid(), target.admin(), temporaryPassword);
    }

    /** Pause (suspended, with a reason) or turn back on (active). */
    public MasjidDetail setStatus(UUID masjidId, String newStatus, String reason, Actor actor) {
        if (!Masjid.STATUS_ACTIVE.equals(newStatus) && !Masjid.STATUS_SUSPENDED.equals(newStatus)) {
            throw new IllegalArgumentException("Status must be 'active' or 'suspended'");
        }
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status -> {
            Masjid masjid = masjid(masjidId);
            String old = masjid.getStatus();
            boolean pause = Masjid.STATUS_SUSPENDED.equals(newStatus);
            masjid.setStatus(newStatus);
            masjid.setPausedAt(pause ? LocalDateTime.now() : null);
            masjid.setPausedBy(pause ? actor.name() : null);
            masjid.setPausedReason(pause ? blankToNull(reason) : null);
            masjidRepository.save(masjid);
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("status", newStatus);
            if (pause && StringUtils.hasText(reason)) {
                values.put("reason", reason.trim());
            }
            activity.record(masjidId, actor.staff(), "UPDATE", PAUSE_REMOVE,
                    pause ? "Paused the masjid" + (StringUtils.hasText(reason) ? " · Reason: " + reason.trim() : "")
                            : "Turned the masjid back on",
                    Map.of("status", old), values, actor.ip(), actor.userAgent());
        }));
        return detail(masjidId);
    }

    /** Removes the masjid: everything stops at once; the data is kept for 30 days. */
    public void remove(UUID masjidId, String confirmName, Actor actor) {
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status -> {
            Masjid masjid = masjid(masjidId);
            if (confirmName == null || !masjid.getName().trim().equalsIgnoreCase(confirmName.trim())) {
                throw MARequestException.forField("confirmName", "Type the masjid’s name exactly to remove it");
            }
            String old = masjid.getStatus();
            masjid.setStatus(Masjid.STATUS_REMOVED);
            masjid.setRemovedAt(LocalDateTime.now());
            masjid.setRemovedBy(actor.name());
            masjidRepository.save(masjid);
            activity.record(masjidId, actor.staff(), "REMOVE", PAUSE_REMOVE, "Removed the masjid",
                    Map.of("status", old), Map.of("status", Masjid.STATUS_REMOVED), actor.ip(), actor.userAgent());
        }));
        log.info("Masjid removed from the console: {}", masjidId);
    }

    public MasjidDetail changePlan(UUID masjidId, String rawPlan, ProductsInput input, Actor actor) {
        String plan = plan(rawPlan);
        Products products = products(plan, input, pricingEnabled);
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status -> {
            Masjid masjid = masjid(masjidId);
            String old = PlanNames.of(masjid.getPlan());
            Products oldProducts = Products.of(masjid);
            masjid.setPlan(plan);
            masjid.setProductApp(products.app());
            masjid.setProductPages(products.pages());
            masjid.setProductScreens(products.screens());
            if (!plan.equals(old)) {
                masjid.setPlanSince(LocalDateTime.now());
            }
            masjid.setPlanSetBy(actor.name());
            masjidRepository.save(masjid);
            String summary = plan.equals(old) ? "Changed the products on the " + PlanNames.name(plan) + " plan"
                    : "Changed the plan from " + PlanNames.name(old) + " to " + PlanNames.name(plan);
            activity.record(masjidId, actor.staff(), "UPDATE", EDIT, summary,
                    Map.of("plan", old, "products", oldProducts), Map.of("plan", plan, "products", products),
                    actor.ip(), actor.userAgent());
        }));
        return detail(masjidId);
    }

    // ---------------------------------------------------------------- helpers

    private List<MasjidRow> rows(UUID onlyId) {
        return TenantContext.runAsRoot(() -> jdbc.query("""
                SELECT m.id, m.slug, m.name, m.status, m.timezone, m.plan, m.product_app, m.product_pages,
                       m.product_screens, m.created_at,
                       s.address ->> 'line1' AS line1, s.address ->> 'city' AS city, s.address ->> 'country' AS country,
                       a.full_name, a.last_login_at, a.first_login_at, a.must_change_password,
                       EXISTS (SELECT 1 FROM prayer_times p WHERE p.masjid_id = m.id) AS has_prayer
                FROM masjids m
                LEFT JOIN masjid_settings s ON s.masjid_id = m.id
                LEFT JOIN LATERAL (
                    SELECT u.full_name, u.last_login_at, u.first_login_at, u.must_change_password
                    FROM admin_masjid_memberships am JOIN admin_users u ON u.id = am.admin_user_id
                    WHERE am.masjid_id = m.id AND NOT u.is_platform_staff
                    ORDER BY am.created_at LIMIT 1
                ) a ON true
                WHERE m.status <> 'removed' AND (CAST(:m AS uuid) IS NULL OR m.id = :m)
                ORDER BY m.created_at DESC
                """, new MapSqlParameterSource("m", onlyId), (rs, i) -> row(rs)));
    }

    private static MasjidRow row(ResultSet rs) throws SQLException {
        String fullName = rs.getString("full_name");
        AdminSummary admin = fullName == null ? null
                : new AdminSummary(fullName, instant(rs, "last_login_at"), instant(rs, "first_login_at"));
        String status = rs.getString("status");
        // Live once the admin has signed in, chosen their own password and added prayer times.
        boolean live = admin != null && admin.firstLoginAt() != null && !rs.getBoolean("must_change_password")
                && rs.getBoolean("has_prayer");
        String lifecycle = Masjid.STATUS_SUSPENDED.equals(status) ? "paused" : live ? "live" : "setup";
        String plan = PlanNames.of(rs.getString("plan"));
        boolean app = rs.getBoolean("product_app") && !"free".equals(plan);
        return new MasjidRow(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"), status,
                rs.getString("timezone"), rs.getString("city"), rs.getString("country"), rs.getString("line1"), plan,
                new Products(app, rs.getBoolean("product_pages"), rs.getBoolean("product_screens")), lifecycle, admin,
                instant(rs, "created_at"));
    }

    private Masjid masjid(UUID id) {
        return masjidRepository.findById(id)
                .filter(m -> !Masjid.STATUS_REMOVED.equals(m.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
    }

    /** The masjid's first admin (not our staff). */
    private AdminUser firstAdmin(UUID masjidId) {
        for (AdminMasjidMembership m : membershipRepository.findByMasjidIdOrderByCreatedAtAsc(masjidId)) {
            AdminUser admin = adminUserRepository.findById(m.getAdminUserId()).orElse(null);
            if (admin != null && !admin.isPlatformStaff()) {
                return admin;
            }
        }
        return null;
    }

    private static void applyDetails(MasjidSettings s, Details d) {
        MasjidSettings.Address address = s.getAddress() != null ? s.getAddress() : new MasjidSettings.Address();
        address.setLine1(blankToNull(d.address()));
        address.setCity(blankToNull(d.city()));
        address.setPostcode(UkFormats.normalizePostcode(d.postcode()));
        address.setCountry(blankToNull(d.country()));
        s.setAddress(address);
        MasjidSettings.Contact contact = s.getContact() != null ? s.getContact() : new MasjidSettings.Contact();
        contact.setPhone(UkFormats.normalizePhone(d.phone()));
        contact.setEmail(d.email() == null ? null : blankToNull(d.email().toLowerCase(Locale.ROOT)));
        s.setContact(contact);
        s.setCharityNumber(blankToNull(d.charityNumber()));
    }

    private String slugProblem(String slug) {
        if (!SLUG.matcher(slug).matches()) {
            return "Use lower-case letters, numbers and dashes (not at the start or end)";
        }
        if (tenancyProperties.getReservedSubdomains().contains(slug)
                || (liveDemoProperties.enabled() && liveDemoProperties.slug().equalsIgnoreCase(slug))) {
            return "This address is kept for Masjid Guide. Pick another one.";
        }
        return null;
    }

    private static String plan(String raw) {
        String plan = raw == null ? "free" : raw.trim().toLowerCase(Locale.ROOT);
        if (!PLANS.contains(plan)) {
            throw MARequestException.forField("plan", "Pick Free, Starter or Pro");
        }
        return plan;
    }

    /**
     * The products a masjid gets. The Application is never on the Free plan (MG-218, B11: the
     * admin's plan page, the set-up steps and the console agree); with pricing off nothing else
     * is held back by the plan.
     */
    static Products products(String plan, ProductsInput input, boolean pricingEnabled) {
        boolean appAllowed = !"free".equals(plan);
        if (input == null) {
            return pricingEnabled
                    ? new Products(appAllowed, true, !"starter".equals(plan))
                    : new Products(appAllowed, true, true);
        }
        return new Products(input.app() && appAllowed, input.pages(), input.screens());
    }

    private static String productState(Masjid m, boolean onPlan, boolean live) {
        if (!onPlan) return "off";
        if (Masjid.STATUS_SUSPENDED.equals(m.getStatus())) return "paused";
        return live ? "live" : "waiting";
    }

    String signInUrl(Masjid masjid) {
        return consoleUrlTemplate.replace("{slug}", masjid.getSlug()).replaceAll("/+$", "");
    }

    private String websiteUrl(Masjid masjid) {
        return "https://" + masjid.getSlug() + "." + websiteDomain;
    }

    private void sendLogin(Masjid masjid, AdminUser admin, String password) {
        String firstName = admin.getFullName().trim().split("\\s+")[0];
        String text = """
                Assalamu alaikum %s,

                %s is now set up on Masjid Guide. Here is your admin login for MG Dashboard.

                Sign in at: %s
                Username: %s
                Temporary password: %s

                When you first sign in, you choose your own password and the temporary one stops working.
                The temporary password works for %d days.

                Masjid Guide
                """.formatted(firstName, masjid.getName(), signInUrl(masjid), admin.getUsername(), password,
                TEMP_PASSWORD_DAYS);
        String html = BrandedEmail.loginDetails(firstName, masjid.getName(), signInUrl(masjid), admin.getUsername(),
                password, TEMP_PASSWORD_DAYS);
        emailService.send(admin.getEmail(), "Your Masjid Guide login for " + masjid.getName(), text, html);
        log.info("Login details emailed for masjid {}", masjid.getId());
    }

    /** Easy to read out on a call: "Cedar-4827-Kite". */
    static String temporaryPassword() {
        return WORDS.get(RANDOM.nextInt(WORDS.size())) + "-" + (1000 + RANDOM.nextInt(9000)) + "-"
                + WORDS.get(RANDOM.nextInt(WORDS.size()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    /** Plan names as the console shows them; anything unknown counts as free. */
    static final class PlanNames {
        private PlanNames() {
        }

        static String of(String raw) {
            String plan = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            return PLANS.contains(plan) ? plan : "free";
        }

        static String name(String plan) {
            return switch (Objects.requireNonNullElse(plan, "free")) {
                case "starter" -> "Starter";
                case "pro" -> "Pro";
                default -> "Free";
            };
        }
    }
}
