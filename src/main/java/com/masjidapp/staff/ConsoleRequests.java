package com.masjidapp.staff;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import com.masjidapp.validation.UkPhone;
import com.masjidapp.validation.UkPostcode;

import java.util.UUID;

/** What the MG Console sends. */
public final class ConsoleRequests {

    private ConsoleRequests() {
    }

    /** Sign in with a username or an email. */
    public record StaffLogin(String username, String email, @NotBlank String password, boolean remember) {
        String login() {
            return username != null && !username.isBlank() ? username.trim() : email == null ? "" : email.trim();
        }
    }

    public record Details(@NotBlank @Size(max = 255) String name,
                          @Size(max = 40) @UkPhone String phone,
                          @Size(max = 200) String address,
                          @Size(max = 80) String city,
                          @Size(max = 20) @UkPostcode String postcode,
                          @Size(max = 60) String country,
                          @Size(max = 40) String charityNumber,
                          @Email @Size(max = 255) String email) {
    }

    public record AdminInput(@NotBlank @Size(max = 100) String fullName,
                             @Size(max = 60) String role,
                             @NotBlank @Email @Size(max = 255) String email,
                             @Size(max = 30) @UkPhone String mobile,
                             @NotBlank @Size(max = 50) String username,
                             @NotBlank @Size(min = 8, max = 72) String temporaryPassword) {
    }

    public record ProductsInput(boolean app, boolean pages, boolean screens) {
    }

    /**
     * Onboarding from the console, or the older form (name, adminEmail, adminFullName), which
     * invites the admin by email to choose a password.
     */
    public record Onboard(@Valid Details details,
                          @NotBlank @Pattern(regexp = "^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$",
                                  message = "Use lower-case letters, numbers and dashes") String slug,
                          @Valid AdminInput admin,
                          String plan,
                          ProductsInput products,
                          boolean emailLoginDetails,
                          UUID callRequestId,
                          String timezone,
                          String name,
                          @Email String adminEmail,
                          String adminFullName) {
        boolean legacy() {
            return details == null && admin == null;
        }

        /** The older form, checked like CreateMasjidRequest. */
        CreateMasjidRequest toLegacy() {
            if (name == null || name.isBlank() || adminEmail == null || adminEmail.isBlank()
                    || adminFullName == null || adminFullName.isBlank()) {
                throw new IllegalArgumentException("Masjid details and the admin's login are required");
            }
            return new CreateMasjidRequest(slug, name, timezone, adminEmail, adminFullName);
        }
    }

    public record Status(@NotBlank String status, @Size(max = 200) String reason) {
    }

    public record Remove(@NotBlank String confirmName) {
    }

    /** {@code products} is still accepted from older consoles and ignored: the plan decides. */
    public record Plan(@NotBlank String plan, ProductsInput products) {
    }

    /** A plan's features to change; keys left out keep their value. */
    public record PlanFeatures(@NotNull java.util.Map<String, Object> features) {
    }

    public record EmailLogin(@NotBlank String temporaryPassword) {
    }

    public record NotAFit(@Size(max = 120) String reason) {
    }
}
