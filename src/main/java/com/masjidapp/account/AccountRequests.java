package com.masjidapp.account;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request bodies for My account. */
public final class AccountRequests {

    private AccountRequests() {
    }

    public record Details(
            @NotBlank(message = "Enter your name") @Size(max = 100, message = "Keep it to 100 characters") String fullName,
            @Size(max = 30, message = "Keep it to 30 characters") String mobile,
            @NotBlank(message = "Enter your email") @Email(message = "Enter a valid email") String email) {
    }

    public record Password(
            @NotBlank(message = "Enter your current password") String currentPassword,
            @NotBlank(message = "Enter a new password") String newPassword) {
    }

    public record Invite(
            @NotBlank(message = "Enter their name") @Size(max = 100, message = "Keep it to 100 characters") String fullName,
            @NotBlank(message = "Enter their email") @Email(message = "Enter a valid email") String email) {
    }

    public record ConfirmEmail(@NotBlank String token) {
    }
}
