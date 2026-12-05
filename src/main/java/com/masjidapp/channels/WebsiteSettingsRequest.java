package com.masjidapp.channels;

import jakarta.validation.Valid;

/** The website's look and what shows on it. Either may be left out to keep it. */
public record WebsiteSettingsRequest(String look, @Valid WebsiteSections sections) {
}
