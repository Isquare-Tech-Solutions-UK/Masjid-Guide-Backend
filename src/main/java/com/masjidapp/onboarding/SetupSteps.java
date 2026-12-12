package com.masjidapp.onboarding;

import java.util.ArrayList;
import java.util.List;

/**
 * The one list of set-up steps a new masjid goes through (MG-218, B11). The admin's
 * first-sign-in wizard (MG Dashboard 13) shows steps 1–4 with these labels, and the MG Console
 * tracks the same keys, with "password" in front. The last step only names the products the
 * masjid has, so a Free-plan masjid never sees the Application.
 */
public final class SetupSteps {

    public static final String PASSWORD = "password";
    public static final String DETAILS = "details";
    public static final String PRAYER = "prayer";
    public static final String DONATIONS = "donations";
    public static final String CHANNELS = "channels";

    /**
     * @param step     the wizard's step number (1–4); 0 for the password, which comes before it
     * @param optional the masjid can leave it for later
     */
    public record Step(String key, int step, String label, boolean optional) {
    }

    private SetupSteps() {
    }

    /** The wizard's steps, in order, for a masjid with these products. */
    public static List<Step> wizard(boolean app, boolean pages, boolean screens) {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(DETAILS, 1, "Masjid details", false));
        steps.add(new Step(PRAYER, 2, "Prayer times", false));
        steps.add(new Step(DONATIONS, 3, "Donations", true));
        steps.add(new Step(CHANNELS, 4, channelsLabel(app, pages, screens), false));
        return steps;
    }

    /** The console's list: the password, then the wizard's steps. */
    public static List<Step> all(boolean app, boolean pages, boolean screens) {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(PASSWORD, 0, "Set their own password", false));
        steps.addAll(wizard(app, pages, screens));
        return steps;
    }

    /** "Application, Pages & Screens", "Pages & Screens", "Screens"... */
    public static String channelsLabel(boolean app, boolean pages, boolean screens) {
        List<String> names = new ArrayList<>();
        if (app) names.add("Application");
        if (pages) names.add("Pages");
        if (screens) names.add("Screens");
        if (names.isEmpty()) return "Products";
        if (names.size() == 1) return names.get(0);
        return String.join(", ", names.subList(0, names.size() - 1)) + " & " + names.get(names.size() - 1);
    }
}
