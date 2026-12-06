package com.masjidapp.quicksettings;

import jakarta.validation.constraints.NotBlank;

/** Request bodies for Quick settings. Names travel in the body: they may hold spaces or "&". */
public final class QuickSettingsRequests {

    private QuickSettingsRequests() {
    }

    public record Add(@NotBlank(message = "Enter a name") String name) {
    }

    /** Rename ({@code newName}) and/or switch on or off ({@code on}); either may be left out. */
    public record Change(@NotBlank String name, String newName, Boolean on) {
    }
}
