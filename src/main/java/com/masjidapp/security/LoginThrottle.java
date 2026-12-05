package com.masjidapp.security;

import com.masjidapp.entity.AdminUser;
import com.masjidapp.exception.AccountLockedException;
import com.masjidapp.exception.InvalidCredentialsException;
import com.masjidapp.repository.AdminUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pauses sign-in for 15 minutes after five wrong passwords, and tells the
 * console how many tries are left.
 *
 * <p>An email that is not an admin is counted the same way (in memory), so the
 * answers never reveal whether an email has an account.
 */
@Component
@RequiredArgsConstructor
public class LoginThrottle {

    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);
    static final String WRONG_PASSWORD = "Invalid email or password";
    private static final int MAX_TRACKED_UNKNOWN = 10_000;

    private final AdminUserRepository adminUserRepository;
    private final Clock clock;

    private final Map<String, Unknown> unknownEmails = new ConcurrentHashMap<>();

    private record Unknown(int failures, Instant lockedUntil, Instant lastSeen) {
    }

    /** Throws {@link AccountLockedException} while the admin's sign-in is paused. */
    public void checkNotLocked(AdminUser admin) {
        LocalDateTime until = admin.getLockedUntil();
        if (until != null && LocalDateTime.now(clock).isBefore(until)) {
            throw new AccountLockedException(toInstant(until));
        }
    }

    /** Counts a wrong password and always throws: wrong password, or locked on the last try. */
    public RuntimeException wrongPassword(AdminUser admin) {
        int failures = admin.getFailedLoginAttempts() + 1;
        if (failures >= MAX_FAILED_ATTEMPTS) {
            LocalDateTime until = LocalDateTime.now(clock).plus(LOCK_DURATION);
            admin.setFailedLoginAttempts(0);
            admin.setLockedUntil(until);
            adminUserRepository.save(admin);
            throw new AccountLockedException(toInstant(until));
        }
        admin.setFailedLoginAttempts(failures);
        adminUserRepository.save(admin);
        throw wrong(MAX_FAILED_ATTEMPTS - failures);
    }

    /** The same answers as {@link #wrongPassword} for an email with no admin account. */
    public RuntimeException unknownEmail(String email) {
        String key = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        Instant now = clock.instant();
        prune(now);
        Unknown current = unknownEmails.get(key);
        if (current != null && current.lockedUntil() != null && now.isBefore(current.lockedUntil())) {
            throw new AccountLockedException(current.lockedUntil());
        }
        int failures = (current == null || current.lockedUntil() != null ? 0 : current.failures()) + 1;
        if (failures >= MAX_FAILED_ATTEMPTS) {
            Instant until = now.plus(LOCK_DURATION);
            unknownEmails.put(key, new Unknown(0, until, now));
            throw new AccountLockedException(until);
        }
        unknownEmails.put(key, new Unknown(failures, null, now));
        throw wrong(MAX_FAILED_ATTEMPTS - failures);
    }

    private static InvalidCredentialsException wrong(int attemptsLeft) {
        return new InvalidCredentialsException(WRONG_PASSWORD, Map.of("attemptsLeft", attemptsLeft));
    }

    private void prune(Instant now) {
        if (unknownEmails.size() < MAX_TRACKED_UNKNOWN) {
            return;
        }
        Instant cutoff = now.minus(LOCK_DURATION);
        unknownEmails.values().removeIf(u -> u.lastSeen().isBefore(cutoff));
        if (unknownEmails.size() >= MAX_TRACKED_UNKNOWN) {
            unknownEmails.clear();
        }
    }

    private Instant toInstant(LocalDateTime time) {
        return time.atZone(clock.getZone()).toInstant();
    }
}
