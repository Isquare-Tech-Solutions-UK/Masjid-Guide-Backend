package com.masjidapp.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** What a reset or invitation link is for, so the console can greet the admin before they type. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResetLinkResponse {

    public static final String READY = "ready";
    public static final String EXPIRED = "expired";
    public static final String USED = "used";
    public static final String REPLACED = "replaced";
    public static final String CANCELLED = "cancelled";

    /** The admin the link belongs to. */
    private String email;

    /** "reset" or "invite". */
    private String purpose;

    /** True once the link can't be used any more (any status but ready). Kept for older screens. */
    private boolean expired;

    /**
     * ready; expired (past its 30 minutes, or 7 days for an invite); used (the
     * password was chosen with it, or with a later link); replaced (a newer
     * link of the same kind was sent); cancelled (the invite was withdrawn).
     */
    private String status;
}
