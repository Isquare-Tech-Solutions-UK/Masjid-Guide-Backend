package com.masjidapp.dto.request;

import com.masjidapp.entity.MasjidSettings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateMasjidSettingsRequest {

    @NotBlank(message = "Masjid name is required")
    @Size(max = 100, message = "Name must not exceed 100 characters")
    private String name;

    @Size(max = 150, message = "Keep the organisation name under 150 characters")
    private String organisation;

    @Size(max = 600, message = "Keep the welcome under 600 characters")
    private String about;

    /** Registered charity number; null keeps the saved one, blank clears it. */
    @Size(max = 40, message = "Keep the charity number to 40 characters")
    private String charityNumber;

    @Valid
    private MasjidSettings.Address address;

    @Valid
    private MasjidSettings.Contact contact;

    private MasjidSettings.Location location;

    private MasjidSettings.Capacity capacity;

    private MasjidSettings.Services services;

    private MasjidSettings.Facilities facilities;
}
