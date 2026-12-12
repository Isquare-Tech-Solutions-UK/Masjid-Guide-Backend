package com.masjidapp.account;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import com.masjidapp.entity.MasjidRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request bodies for My account. */
public final class AccountRequests {

    private AccountRequests() {
    }

    public record Details(
            @NotBlank(message = "Enter your name") @Size(max = 100, message = "Keep it to 100 characters") String fullName,
            @Size(max = 30, message = "Keep it to 30 characters") @com.masjidapp.validation.UkPhone String mobile,
            @NotBlank(message = "Enter your email") @Email(message = "Enter a valid email") String email) {
    }

    public record Password(
            @NotBlank(message = "Enter your current password") String currentPassword,
            @NotBlank(message = "Enter a new password") String newPassword) {
    }

    /** role: owner or admin (the default). */
    public record Invite(
            @NotBlank(message = "Enter their name") @Size(max = 100, message = "Keep it to 100 characters") String fullName,
            @NotBlank(message = "Enter their email") @Email(message = "Enter a valid email") String email,
            MasjidRole role) {
    }

    public record Role(@NotNull(message = "Choose owner or admin") MasjidRole role) {
    }

    /**
     * Progress in the first-sign-in onboarding. step: the first unfinished
     * one (0–4). status: "done" after the last step, "skipped" to leave early;
     * leave it out to stay in onboarding.
     */
    public record Onboarding(
            @Min(value = 0, message = "Unknown step") @Max(value = 4, message = "Unknown step") Integer step,
            Boolean donationsLater,
            @Pattern(regexp = "pending|done|skipped", message = "Unknown status") String status) {
    }

    public record ConfirmEmail(@NotBlank String token) {
    }
}
