package com.masjidapp.local;

import com.masjidapp.demo.DemoProperties;
import com.masjidapp.email.BrandedEmail;
import com.masjidapp.email.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** Keeps the details and tells the team (the same inbox as demo bookings, app.demo.notify-email). */
@Service
@RequiredArgsConstructor
@Slf4j
public class LocalBusinessInterestService {

    private final LocalBusinessInterestRepository repository;
    private final EmailService emailService;
    private final DemoProperties demoProperties;

    @Transactional
    public void register(LocalBusinessInterestRequest r) {
        if (r.website() != null && !r.website().isBlank()) {
            log.info("Local business interest dropped: honeypot filled");
            return;
        }
        LocalBusinessInterest saved = repository.save(LocalBusinessInterest.builder()
                .businessName(r.businessName().trim())
                .email(r.email().trim())
                .nearestMasjid(r.nearestMasjid().trim())
                .whatTheyDo(r.whatTheyDo() == null || r.whatTheyDo().isBlank() ? null : r.whatTheyDo().trim())
                .createdAt(Instant.now())
                .build());
        String body = """
                %s wants to hear when local businesses opens.

                Email: %s
                Nearest masjid: %s
                What they do: %s
                """.formatted(saved.getBusinessName(), saved.getEmail(), saved.getNearestMasjid(),
                saved.getWhatTheyDo() == null ? "—" : saved.getWhatTheyDo());
        String to = demoProperties.notifyEmail();
        if (to == null || to.isBlank()) {
            log.info("Local business interest (no app.demo.notify-email set):\n{}", body);
            return;
        }
        try {
            String html = BrandedEmail.teamNotice("New local business interest",
                    saved.getBusinessName() + " wants to hear when local businesses opens.",
                    List.of(
                            new BrandedEmail.Detail("Email", saved.getEmail(), false),
                            new BrandedEmail.Detail("Nearest masjid", saved.getNearestMasjid(), false),
                            new BrandedEmail.Detail("What they do",
                                    saved.getWhatTheyDo() == null ? "—" : saved.getWhatTheyDo(), false)));
            emailService.send(to, "Local business interest: " + saved.getBusinessName(), body, html);
        } catch (RuntimeException e) {
            log.warn("Local business interest email failed: {}", e.getMessage());
        }
    }
}
