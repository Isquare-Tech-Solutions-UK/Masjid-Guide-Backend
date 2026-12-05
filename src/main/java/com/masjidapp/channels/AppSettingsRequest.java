package com.masjidapp.channels;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The app's name under the icon and its brand colour. */
public record AppSettingsRequest(
        @NotBlank(message = "Enter the app’s name")
        @Size(max = 30, message = "Keep it to 30 characters so it fits under the icon")
        String appName,
        @NotBlank(message = "Pick a colour")
        @Pattern(regexp = "^#[0-9a-fA-F]{6}$", message = "Pick one of the colours")
        String brandColour) {
}
