package com.masjidapp.quicksettings;

import java.util.List;

/** My Masjid → Quick settings: the short lists an admin can change. */
public record QuickSettings(List<EventType> eventTypes, int maxEventTypes,
                            List<Category> categories, int maxCategories) {

    /** @param upcomingEvents events of this type still to come; a type with any can't be switched off */
    public record EventType(String name, boolean on, long upcomingEvents) {
    }

    /**
     * @param campaigns     campaigns in this category (not cancelled)
     * @param liveCampaigns active or paused; a category with any can't be switched off
     */
    public record Category(String name, boolean on, long campaigns, long liveCampaigns) {
    }
}
