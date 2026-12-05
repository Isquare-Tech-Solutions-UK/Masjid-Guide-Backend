package com.masjidapp.tenant;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Which masjid the current thread is working for.
 * <p>
 * Three states:
 * <ul>
 *   <li><b>tenant</b> - a masjid id; every query is limited to that masjid.</li>
 *   <li><b>root</b> - platform-wide work (schedulers looping over masjids,
 *       migrations, staff tools). Nothing is filtered. Use {@link #runAsRoot}
 *       and keep the scope as small as possible.</li>
 *   <li><b>none</b> - no masjid known. Masjid-owned tables return nothing and
 *       writes to them fail, so a missing tenant can never leak data.</li>
 * </ul>
 * Set per request by {@link TenantResolutionFilter}; always cleared afterwards.
 */
public final class TenantContext {

    private record State(UUID masjidId, boolean root) {
    }

    private static final ThreadLocal<State> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static Optional<UUID> currentMasjidId() {
        State state = CURRENT.get();
        return state == null ? Optional.empty() : Optional.ofNullable(state.masjidId());
    }

    /** The current masjid id, or an exception when there is none. */
    public static UUID requireMasjidId() {
        return currentMasjidId().orElseThrow(() -> new MissingTenantException("No masjid for this request"));
    }

    public static boolean isRoot() {
        State state = CURRENT.get();
        return state != null && state.root();
    }

    public static void set(UUID masjidId) {
        CURRENT.set(new State(masjidId, false));
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Runs {@code work} for one masjid, then restores whatever was set before. */
    public static <T> T runAs(UUID masjidId, Supplier<T> work) {
        State previous = CURRENT.get();
        CURRENT.set(new State(masjidId, false));
        try {
            return work.get();
        } finally {
            restore(previous);
        }
    }

    public static void runAs(UUID masjidId, Runnable work) {
        runAs(masjidId, () -> {
            work.run();
            return null;
        });
    }

    /** Runs {@code work} with no masjid filter. Only for platform-wide work. */
    public static <T> T runAsRoot(Supplier<T> work) {
        State previous = CURRENT.get();
        CURRENT.set(new State(null, true));
        try {
            return work.get();
        } finally {
            restore(previous);
        }
    }

    public static void runAsRoot(Runnable work) {
        runAsRoot(() -> {
            work.run();
            return null;
        });
    }

    private static void restore(State previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
