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

    /** Emails a new admin a link (valid 7 days) to choose their first password. */
    void sendInvite(AdminUser admin, Masjid masjid);

    /** Sets a new password from a link. Fails if the link is unknown, used or expired. */
    void resetPassword(String token, String newPassword);

    /**
     * Who a link is for and whether it still works. Fails like an expired link
     * when the token is unknown.
     */
    ResetLinkResponse checkLink(String token);
}
