package com.masjidapp.tv;

import com.masjidapp.dto.response.MasjidRef;
import com.masjidapp.entity.Masjid;
import com.masjidapp.exception.ConflictException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.MasjidRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/**
 * Pairs a masjid TV with its masjid.
 *
 * <ol>
 *   <li>The TV asks for a code ({@link #start()}) and shows it, e.g. {@code K7Q 4MZ}.</li>
 *   <li>An admin enters the code in the console ({@link #claim}), which links it to their masjid.</li>
 *   <li>The TV polls with its secret poll token ({@link #status}) until it is paired, then
 *       names that masjid with {@code X-Masjid-Id} like the mobile app does.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TvPairingService {

    /** No 0/O, 1/I/L or 5/S: the code is read off a TV across a room. */
    static final String ALPHABET = "ABCDEFGHJKMNPQRTUVWXYZ2346789";
    static final int CODE_LENGTH = 6;
    static final Duration CODE_LIFETIME = Duration.ofMinutes(10);
    /** How long a paired TV may still read its result. */
    static final Duration PAIRED_LIFETIME = Duration.ofMinutes(10);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final TvPairingRepository pairingRepository;
    private final TvScreenRepository screenRepository;
    private final TvDisplayService displayService;
    private final MasjidRepository masjidRepository;
    private final Clock clock;

    public record Started(String code, String pollToken, long expiresIn) {
    }

    public record Status(boolean paired, MasjidRef masjid) {
    }

    @Transactional
    public Started start() {
        LocalDateTime now = now();
        pairingRepository.deleteExpiredBefore(now);
        String pollToken = randomToken();
        for (int attempt = 0; attempt < 5; attempt++) {
            String code = randomCode();
            if (pairingRepository.findByCode(code).isPresent()) {
                continue;
            }
            pairingRepository.save(TvPairing.builder()
                    .code(code)
                    .pollTokenHash(hash(pollToken))
                    .expiresAt(now.plus(CODE_LIFETIME))
                    .build());
            return new Started(code, pollToken, CODE_LIFETIME.toSeconds());
        }
        throw new IllegalStateException("Could not find a free pairing code");
    }

    @Transactional(readOnly = true)
    public Status status(String pollToken) {
        TvPairing pairing = pairingRepository.findByPollTokenHash(hash(pollToken == null ? "" : pollToken))
                .filter(p -> now().isBefore(p.getExpiresAt()))
                .orElseThrow(() -> new ResourceNotFoundException("This pairing has expired. Show a new code."));
        if (!pairing.isPaired()) {
            return new Status(false, null);
        }
        Masjid masjid = masjidRepository.findById(pairing.getMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
        return new Status(true, MasjidRef.of(masjid));
    }

    /** Links the TV showing {@code code} to {@code masjidId}. */
    @Transactional
    public MasjidRef claim(String code, UUID masjidId, UUID adminUserId) {
        return claim(code, masjidId, adminUserId, null);
    }

    /** As {@link #claim(String, UUID, UUID)}, naming the screen ("Screen N" when blank). */
    @Transactional
    public MasjidRef claim(String code, UUID masjidId, UUID adminUserId, String screenName) {
        String normalised = normalise(code);
        LocalDateTime now = now();
        TvPairing pairing = pairingRepository.findByCode(normalised)
                .filter(p -> now.isBefore(p.getExpiresAt()))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "That code is not valid or has expired. Check the TV and try again."));
        if (pairing.isPaired()) {
            throw new ConflictException("That TV has already been paired.");
        }
        Masjid masjid = masjidRepository.findById(masjidId)
                .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
        if (!masjid.isProductScreens()) {
            masjid.setProductScreens(true); // a screen is connected, so the masjid has Screens (MG-218, B5)
            masjidRepository.save(masjid);
        }
        pairing.setMasjidId(masjidId);
        pairing.setPairedBy(adminUserId);
        pairing.setPairedAt(now);
        pairing.setExpiresAt(now.plus(PAIRED_LIFETIME));
        pairingRepository.save(pairing);
        // The TV keeps its poll token and names itself with it from now on.
        screenRepository.save(TvScreen.builder()
                .name(screenName != null && !screenName.isBlank() ? screenName.trim() : "Screen " + (screenRepository.count() + 1))
                .tokenHash(pairing.getPollTokenHash())
                .pairedBy(adminUserId)
                .pairedAt(now)
                .lastSeenAt(now)
                .build());
        log.info("TV paired: masjid={}, by admin {}", masjid.getSlug(), adminUserId);
        return MasjidRef.of(masjid);
    }

    /**
     * A paired TV checks in with the token it paired with. Answers 404 when the
     * screen was removed, so the TV goes back to showing a pairing code.
     */
    @Transactional
    public TvDisplayService.ScreenDisplay heartbeat(String screenToken) {
        TvScreen screen = screenByToken(screenToken);
        screen.setLastSeenAt(now());
        screenRepository.save(screen);
        return displayService.display(screen);
    }

    /** The TV's own menu changes its name or layout (null leaves a field as it is). */
    @Transactional
    public TvDisplayService.ScreenDisplay updateScreen(String screenToken, String name, String layout) {
        TvScreen screen = screenByToken(screenToken);
        screen.setLastSeenAt(now());
        return displayService.updateScreen(screen, name, layout);
    }

    /** The TV's own menu disconnects it (05.02): it leaves the admin's list. */
    @Transactional
    public void disconnect(String screenToken) {
        TvScreen screen = screenByToken(screenToken);
        screenRepository.delete(screen);
        log.info("TV screen disconnected from the TV: {}", screen.getId());
    }

    private TvScreen screenByToken(String screenToken) {
        return screenRepository.findByTokenHash(hash(screenToken == null ? "" : screenToken))
                .orElseThrow(() -> new ResourceNotFoundException("This screen isn't connected any more. Show a new code."));
    }

    /** Accepts what people type: lower case, spaces, dots or dashes. */
    static String normalise(String code) {
        return code == null ? "" : code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    private static String randomCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
