package com.masjidapp.controller.stripe;

import com.masjidapp.exception.MARequestException;
import com.masjidapp.config.StripeConfig;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.service.StripeAccountService;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.service.impl.StripeServiceImpl;
import com.masjidapp.service.impl.StripeWebhookServiceImpl;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Account;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/webhooks/stripe")
@AllArgsConstructor
@Slf4j
@Tag(name = "Stripe Webhooks", description = "Stripe event webhooks — internal use only")
@Hidden
public class StripeWebhookController {

    private final StripeWebhookServiceImpl stripeWebhookServiceImpl;
    private final SettingsRepository settingsRepository;
    private final StripeAccountService stripeAccountService;
    private final StripeConfig stripeConfig;
    private final EntityManagerFactory entityManagerFactory;

    /** The events each masjid on legacy keys subscribed its own webhook endpoint to. */
    public static final List<String> EVENTS = List.of(
            "payment_intent.succeeded", "payment_intent.payment_failed", "payment_intent.canceled");

    /**
     * The events the platform's Connect webhook ({@code /webhooks/stripe/connect},
     * "Events on connected accounts") listens to.
     */
    public static final List<String> CONNECT_EVENTS = List.of(
            "payment_intent.succeeded", "payment_intent.payment_failed", "payment_intent.canceled",
            "account.updated", "account.application.deauthorized");

    /**
     * Stripe Connect (MG-223): one endpoint for every connected masjid. The event's
     * account names the masjid; an account no masjid has connected is acknowledged
     * and ignored.
     */
    @PostMapping("/connect")
    @ResponseStatus(HttpStatus.OK)
    public ResponseEntity<Map<String, Boolean>> connectNotification(@RequestBody String request,
                                                                   @RequestHeader("Stripe-Signature") String stripeSignature) throws EventDataObjectDeserializationException {
        String signingSecret = stripeConfig.getConnectWebhookSecret();
        if (signingSecret == null || signingSecret.isBlank()) {
            log.warn("Stripe Connect webhook received but STRIPE_CONNECT_WEBHOOK_SECRET is not set — rejecting");
            throw new MARequestException("Stripe Connect webhook signing secret is not configured");
        }
        Event event;
        try {
            event = Webhook.constructEvent(request, stripeSignature, signingSecret);
        } catch (SignatureVerificationException e) {
            throw new MARequestException("Stripe signature verification failed");
        }
        String accountId = event.getAccount();
        UUID masjidId = accountId == null ? null : TenantContext.runAsRoot(() ->
                settingsRepository.findByStripeAccountId(accountId).map(MasjidSettings::getMasjidId).orElse(null));
        if (masjidId == null) {
            log.info("Stripe Connect event {} ({}) for account {}, which no masjid has connected; ignored", event.getId(), event.getType(), accountId);
            return ResponseEntity.ok(Map.of("received", true));
        }
        log.info("Stripe Connect webhook verified: id={} type={} masjid={}", event.getId(), event.getType(), masjidId);
        TenantContext.runAs(masjidId, () -> inMasjidSession(() -> {
            switch (event.getType()) {
                case "account.application.deauthorized" -> stripeAccountService.accountDeauthorized();
                case "account.updated" -> {
                    StripeObject object = event.getDataObjectDeserializer().getObject().orElse(null);
                    if (object instanceof Account account) {
                        String name = account.getBusinessProfile() != null ? account.getBusinessProfile().getName() : null;
                        stripeAccountService.accountUpdated(Boolean.TRUE.equals(account.getChargesEnabled()), name);
                    }
                }
                default -> {
                    try {
                        processStripeEvent(event);
                    } catch (EventDataObjectDeserializationException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
        }));
        return ResponseEntity.ok(Map.of("received", true));
    }

    /**
     * The address 1.0 (prod before 2.0) gave masjids to add in Stripe: no masjid in
     * the path. Kept so donations on prod keep being confirmed after the release,
     * until each masjid moves to {@code /webhooks/stripe/{masjidId}}. The masjid is
     * the one whose signing secret verifies the event ({@code app.tenancy.default-slug},
     * when set, narrows it to that masjid).
     */
    @PostMapping({"", "/"})
    @ResponseStatus(HttpStatus.OK)
    public ResponseEntity<Map<String, Boolean>> unscopedNotification(@RequestBody String request,
                                                                    @RequestHeader("Stripe-Signature") String stripeSignature) {
        Optional<UUID> resolved = TenantContext.currentMasjidId();
        List<MasjidSettings> candidates = TenantContext.runAsRoot(() -> resolved
                .map(id -> settingsRepository.findByMasjidId(id).stream().toList())
                .orElseGet(settingsRepository::findAll));
        for (MasjidSettings settings : candidates) {
            String secret = settings.getStripeWebhookSecret();
            if (secret == null || secret.isBlank()) continue;
            Event event;
            try {
                event = Webhook.constructEvent(request, stripeSignature, secret);
            } catch (SignatureVerificationException e) {
                continue;
            }
            UUID masjidId = settings.getMasjidId();
            log.info("Stripe webhook (unscoped address) verified: id={} type={} masjid={}", event.getId(), event.getType(), masjidId);
            TenantContext.runAs(masjidId, () -> inMasjidSession(() -> {
                try {
                    processStripeEvent(event);
                } catch (EventDataObjectDeserializationException e) {
                    throw new IllegalStateException(e);
                }
            }));
            return ResponseEntity.ok(Map.of("received", true));
        }
        log.warn("Stripe webhook on the unscoped address matched no masjid's signing secret — rejecting");
        throw new MARequestException("Stripe signature verification failed");
    }

    // Legacy keys: /webhooks/stripe/{masjidId} is the endpoint a masjid registered in
    // its own Stripe dashboard before Stripe Connect; TenantResolutionFilter reads the
    // masjid from the path. It keeps working until the masjid connects with Stripe.
    @PostMapping("/{masjidId}")
    @ResponseStatus(HttpStatus.OK)
    public ResponseEntity<Map<String, Boolean>> stripeNotification(@RequestBody String request,
                                                                  @RequestHeader("Stripe-Signature") String stripeSignature) throws EventDataObjectDeserializationException {
        // The signing secret belongs to the charity's own Stripe account (stored encrypted).
        String signingSecret = settingsRepository.findByMasjidId(TenantContext.requireMasjidId())
                .map(s -> s.getStripeWebhookSecret())
                .orElse(null);
        if (signingSecret == null) {
            log.warn("Stripe webhook received but no signing secret configured — rejecting");
            throw new MARequestException("Stripe webhook signing secret is not configured");
        }

        Event event;
        try {
            event = Webhook.constructEvent(request, stripeSignature, signingSecret);
            log.info("Stripe webhook verified: id={} type={}", event.getId(), event.getType());
        } catch (SignatureVerificationException e) {
            // Do not log the payload or signature — avoids leaking PII / aiding forgery.
            throw new MARequestException("Stripe signature verification failed");
        }
        processStripeEvent(event);
        return ResponseEntity.ok(Map.of("received", true));
    }

    /**
     * Runs {@code work} with one session for the current masjid open throughout, as
     * open-session-in-view gives the per-masjid endpoint (this path is excluded from
     * it because the masjid is only known once the event is read).
     */
    private void inMasjidSession(Runnable work) {
        EntityManager em = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(entityManagerFactory, new EntityManagerHolder(em));
        try {
            work.run();
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            EntityManagerFactoryUtils.closeEntityManager(em);
        }
    }

    private void processStripeEvent(Event event) throws EventDataObjectDeserializationException {
        EventDataObjectDeserializer dataObjectDeserializer = event.getDataObjectDeserializer();
        StripeObject stripeObject;
        if (dataObjectDeserializer.getObject().isPresent()) {
            stripeObject = dataObjectDeserializer.getObject().get();
        } else {
            log.warn("Stripe object deserialization failed, using unsafe fallback");
            stripeObject = dataObjectDeserializer.deserializeUnsafe();
        }
        if (!belongsToThisMasjid(stripeObject)) {
            // Acknowledge so Stripe stops retrying, but never touch another masjid's donation.
            log.warn("Stripe event {} names another masjid; ignored", event.getId());
            return;
        }
        handleStripeWebHookFlow(event, stripeObject);
    }

    /** An intent created by 2.0 names its masjid; it must be the masjid of this endpoint. */
    private static boolean belongsToThisMasjid(StripeObject stripeObject) {
        if (!(stripeObject instanceof PaymentIntent intent) || intent.getMetadata() == null) {
            return true;
        }
        String masjidId = intent.getMetadata().get(StripeServiceImpl.MASJID_ID_METADATA);
        return masjidId == null || masjidId.equals(TenantContext.requireMasjidId().toString());
    }

    private void handleStripeWebHookFlow(Event event, StripeObject stripeObject) {
        switch (event.getType()) {
            case "payment_intent.succeeded":
                stripeWebhookServiceImpl.handlePaymentIntentSucceeded(stripeObject);
                break;
            case "payment_intent.payment_failed":
                stripeWebhookServiceImpl.handlePaymentIntentFailed(stripeObject);
                break;
            case "payment_intent.canceled":
                stripeWebhookServiceImpl.handlePaymentIntentCanceled(stripeObject);
                break;
            default:
                log.info("Unhandled event type: [{}]", event.getType());
        }
    }

}