package com.masjidapp.channels;

/**
 * What the masjid website needs to draw itself: whether it is on, its look and
 * which parts show, and the app's store links for its "Get the app" parts.
 * The content comes from the other member endpoints.
 */
public record MemberWebsite(boolean enabled, String name, String address, String look, String brandColour,
                            WebsiteSections sections, String appStoreUrl, String playStoreUrl) {
}
