package com.masjidapp.staff;

import com.masjidapp.demo.DemoBooking;
import com.masjidapp.demo.DemoBookingRepository;
import com.masjidapp.demo.DemoBookingService;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.staff.ConsoleViews.CallRequest;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Calls booked on masjidguide.com, as the MG Console's call requests. */
@Service
@RequiredArgsConstructor
public class ConsoleCalls {

    private final DemoBookingRepository bookings;
    private final TransactionTemplate transactionTemplate;

    public List<CallRequest> list() {
        return TenantContext.runAsRoot(() -> bookings.findAll(Sort.by("startsAt")).stream().map(ConsoleCalls::view).toList());
    }

    public CallRequest get(UUID id) {
        return TenantContext.runAsRoot(() -> view(booking(id)));
    }

    /** Moves it to Done. Onboarding can still start from it later. */
    public CallRequest notAFit(UUID id, String reason, String by) {
        return TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            DemoBooking booking = booking(id);
            booking.setStatus("not_a_fit");
            booking.setReason(reason == null || reason.isBlank() ? null : reason.trim());
            booking.setHandledBy(by);
            booking.setHandledAt(Instant.now());
            return view(bookings.save(booking));
        }));
    }

    private DemoBooking booking(UUID id) {
        return bookings.findById(id).orElseThrow(() -> new ResourceNotFoundException("Call request not found"));
    }

    static CallRequest view(DemoBooking b) {
        return new CallRequest(b.getId(), b.getStartsAt(), DemoBookingService.CALL_LENGTH.toMinutes(), b.getMasjidName(),
                b.getTown(), b.getName(), b.getPhone(), b.getEmail(), b.getTopics(), b.getStatus(), b.getHandledBy(),
                b.getHandledAt(), b.getReason(), b.getMasjidId(), b.getCreatedAt());
    }
}
