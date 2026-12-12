package com.masjidapp.demo;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.masjidapp.validation.UkPhone;

import java.time.Instant;
import java.util.List;

/** {@code website} is a hidden honeypot field: leave it empty. */
public record DemoBookingRequest(
        @NotNull(message = "Pick a time") Instant startsAt,
        @NotBlank(message = "Enter your name") @Size(max = 80, message = "Keep it under 80 characters") String name,
        @NotBlank(message = "Enter your email") @Email(message = "Enter a valid email")
        @Size(max = 160, message = "Keep it under 160 characters") String email,
        @NotBlank(message = "Enter your masjid’s name") @Size(max = 120, message = "Keep it under 120 characters")
        String masjidName,
        @NotBlank(message = "Enter your town") @Size(max = 80, message = "Keep it under 80 characters") String town,
        @Size(max = 40, message = "Keep it under 40 characters") @UkPhone String phone,
        @Size(max = 6, message = "Pick from the list") List<String> topics,
        String website) {
}
