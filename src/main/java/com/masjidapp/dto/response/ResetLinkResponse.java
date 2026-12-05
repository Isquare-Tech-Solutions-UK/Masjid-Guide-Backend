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

    /** The admin the link belongs to. */
    private String email;

    /** "reset" or "invite". */
    private String purpose;

    /** True once the link is used, replaced by a newer one, or past its time. */
    private boolean expired;
}
