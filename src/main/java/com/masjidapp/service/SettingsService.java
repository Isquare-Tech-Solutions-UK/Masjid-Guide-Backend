package com.masjidapp.service;

import com.masjidapp.dto.request.UpdateMasjidSettingsRequest;
import com.masjidapp.dto.request.UpdatePaymentSettingsRequest;
import com.masjidapp.dto.response.MasjidSettingsResponse;
import com.masjidapp.dto.response.MemberMasjidInfoResponse;
import org.springframework.web.multipart.MultipartFile;

public interface SettingsService {

    MasjidSettingsResponse getSettings();

    MasjidSettingsResponse updateSettings(UpdateMasjidSettingsRequest request);

    MasjidSettingsResponse updatePaymentSettings(UpdatePaymentSettingsRequest request);

    MemberMasjidInfoResponse getMasjidInfo();

    /** Replace the masjid's logo with a square PNG or JPEG of at least {@code 1024 × 1024}. */
    MasjidSettingsResponse updateLogo(MultipartFile file);

    com.masjidapp.dto.settings.DonationOptions getDonationOptions();

    /** Changes the options given; the others keep their value. */
    com.masjidapp.dto.settings.DonationOptions updateDonationOptions(com.masjidapp.dto.settings.DonationOptions options);
}
