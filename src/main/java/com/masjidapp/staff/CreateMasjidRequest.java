package com.masjidapp.staff;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Onboards a masjid and its first admin.
 *
 * @param slug          subdomain: lower-case letters, digits and hyphens
 * @param timezone      IANA zone; Europe/London when empty
 * @param adminEmail    the admin gets an email to choose a password
 */
public record CreateMasjidRequest(
        @NotBlank @Size(max = 63)
        @Pattern(regexp = "^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$",
                message = "Use lower-case letters, digits and hyphens (not at the start or end)")
        String slug,

        @NotBlank @Size(max = 100)
        String name,

        @Size(max = 64)
        String timezone,

        @NotBlank @Email
        String adminEmail,

        @NotBlank @Size(max = 100)
        String adminFullName) {
}
