package com.masjidapp.demo;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** masjidguide.com "Book a demo" (01.13 to 01.15). Public: no API key and no masjid. */
@RestController
@RequestMapping("/public/demo")
@RequiredArgsConstructor
@EnableConfigurationProperties(DemoProperties.class)
@Tag(name = "Public demo booking", description = "Book a demo call from the product site")
public class PublicDemoController {

    private final DemoBookingService service;

    @Operation(summary = "Free demo call times",
            description = "Weekdays over the next two weeks, by day. Times are in the answer's zone (Europe/London).")
    @GetMapping("/slots")
    public ResponseEntity<ApiResponse<List<DemoBookingService.Day>>> slots() {
        return ResponseEntity.ok(ApiResponse.success(service.slots()));
    }

    @Operation(summary = "Book a demo call",
            description = "startsAt must be one of the free times. 409 when someone booked it first. "
                    + "The team and the person booking get an email.")
    @PostMapping("/bookings")
    public ResponseEntity<ApiResponse<DemoBookingService.Booking>> book(@Valid @RequestBody DemoBookingRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(service.book(r)));
    }
}
