package com.masjidapp.service;

import com.masjidapp.dto.response.ResetLinkResponse;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;

public interface PasswordResetService {

    /**
     * "Forgot password" for the current masjid. Emails a 30-minute link if the
     * email belongs to an active admin of this masjid; otherwise does nothing.
     * Never says which, so the endpoint cannot be used to find admins.
     */
    void requestReset(String email);

    /**
     * As {@link #requestReset(String)}, from a network address. A few requests
     * per email and per address in 15 minutes send an email; more are quietly
     * ignored (MG-231).
     */
    void requestReset(String email, String address);

    /** Emails a new admin a link (valid 7 days) to choose their first password. */
    void sendInvite(AdminUser admin, Masjid masjid);

    /**
     * Sets a new password from a link. Fails with TOKEN_EXPIRED when it has
     * expired, LINK_USED when it was used or replaced by a newer link, and
     * LINK_INVALID when it is unknown or the invite was cancelled.
     */
    void resetPassword(String token, String newPassword);

    /**
     * Who a link is for and its status (ready, expired, used or replaced).
     * Fails with LINK_INVALID when the token is unknown or the invite was cancelled.
     */
    ResetLinkResponse checkLink(String token);

    /**
     * From an expired invitation link (MG-228): emails the invitee a fresh
     * 7-day invite, if they still haven't chosen a password and are still an
     * admin of the masjid. Answers the email it went to.
     */
    String renewInvite(String token);
}
