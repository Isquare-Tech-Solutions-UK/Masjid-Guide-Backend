package com.masjidapp.channels;

import jakarta.validation.constraints.Size;

/** The store links the admin pastes once the app is published, and the default share message. */
public record ShareSettingsRequest(
        @Size(max = 300, message = "That link is too long") String appStoreUrl,
        @Size(max = 300, message = "That link is too long") String playStoreUrl,
        @Size(max = 500, message = "Keep the message under 500 characters") String shareMessage) {
}
