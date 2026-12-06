package com.masjidapp.local;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {@code website} is a hidden honeypot field: leave it empty. */
public record LocalBusinessInterestRequest(
        @NotBlank(message = "Enter your business name") @Size(max = 120, message = "Keep it under 120 characters")
        String businessName,
        @NotBlank(message = "Enter your email") @Email(message = "Enter a valid email")
        @Size(max = 160, message = "Keep it under 160 characters") String email,
        @NotBlank(message = "Enter your nearest masjid") @Size(max = 120, message = "Keep it under 120 characters")
        String nearestMasjid,
        @Size(max = 160, message = "Keep it under 160 characters") String whatTheyDo,
        String website) {
}
