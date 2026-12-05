package com.masjidapp.exception;

import com.masjidapp.dto.response.MasjidRef;

import java.util.List;

/**
 * The admin belongs to several masjids and the sign-in named none. Answered
 * with 409 MASJID_CHOICE_REQUIRED and the masjids to choose from; the console
 * then signs in again with masjidId.
 */
public class MasjidChoiceRequiredException extends RuntimeException {

    private final transient List<MasjidRef> masjids;

    public MasjidChoiceRequiredException(List<MasjidRef> masjids) {
        super("Choose which masjid to sign in to");
        this.masjids = masjids;
    }

    public List<MasjidRef> getMasjids() {
        return masjids;
    }
}
