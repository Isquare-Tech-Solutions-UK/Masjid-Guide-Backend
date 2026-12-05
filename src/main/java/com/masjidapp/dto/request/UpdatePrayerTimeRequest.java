package com.masjidapp.dto.request;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdatePrayerTimeRequest {

    private String hijriDate;

    private JsonNode prayers;

    private JsonNode jumuahTimes;

    /**
     * True: tell everyone with the app what changed ("Asr Jama'ah today is now 16:45").
     * False or missing: the app is only asked to refresh, without a visible notification.
     */
    private Boolean notifyMembers;

}
