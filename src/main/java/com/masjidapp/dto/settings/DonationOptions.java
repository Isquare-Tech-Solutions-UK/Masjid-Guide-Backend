package com.masjidapp.dto.settings;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The masjid-wide donation options on Donations & bank. In an update, a missing field keeps its value. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Masjid-wide donation options")
public class DonationOptions {

    @Schema(description = "Donors may tick a box to cover the processing fee")
    private Boolean coverFee;

    @Schema(description = "Donors may hide their name from the campaign page")
    private Boolean anonymous;

    @Schema(description = "Campaigns may show recent donors (first name and initial only)")
    private Boolean recentDonors;

    @Schema(description = "Read only: Stripe's card fee as a fraction (0.015 for 1.5%), the rate checkout uses")
    private java.math.BigDecimal feePercent;

    @Schema(description = "Read only: Stripe's fixed card fee in pounds (0.20)")
    private java.math.BigDecimal feeFixed;
}
