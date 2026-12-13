package com.masjidapp.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limits "forgot password" emails (MG-231): a few per email address and a few
 * more per network address in any 15 minutes. Over the limit no email is
 * sent, but the answer stays the same, so the limit never reveals whether an
 * email belongs to an admin.
 */
@Component
public class ResetRequestLimiter {

    public static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int MAX_TRACKED = 20_000;

    private final Clock clock;
    private final int perEmail;
    private final int perAddress;
    private final Map<String, Deque<Instant>> requests = new ConcurrentHashMap<>();

    public ResetRequestLimiter(Clock clock,
                               @Value("${app.security.reset-requests.per-email:3}") int perEmail,
                               @Value("${app.security.reset-requests.per-address:10}") int perAddress) {
        this.clock = clock;
        this.perEmail = perEmail;
        this.perAddress = perAddress;
    }

    /** Counts a request; false when the email or the address has asked too often. */
    public boolean allow(String email, String address) {
        Instant now = clock.instant();
        if (requests.size() > MAX_TRACKED) {
            prune(now);
        }
        boolean emailOk = take("email:" + email.trim().toLowerCase(Locale.ROOT), perEmail, now);
        boolean addressOk = address == null || address.isBlank() || take("address:" + address, perAddress, now);
        return emailOk && addressOk;
    }

    /** Forgets every count (tests). */
    public void clear() {
        requests.clear();
    }

    private boolean take(String key, int max, Instant now) {
        Deque<Instant> times = requests.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            Instant since = now.minus(WINDOW);
            while (!times.isEmpty() && !times.peekFirst().isAfter(since)) {
                times.pollFirst();
            }
            if (times.size() >= max) {
                return false;
            }
            times.addLast(now);
            return true;
        }
    }

    private void prune(Instant now) {
        Instant since = now.minus(WINDOW);
        requests.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                return e.getValue().isEmpty() || !e.getValue().peekLast().isAfter(since);
            }
        });
    }
}
