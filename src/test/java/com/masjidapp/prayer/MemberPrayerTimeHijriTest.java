package com.masjidapp.prayer;

import com.masjidapp.dto.response.MemberPrayerTimeResponse;
import com.masjidapp.entity.PrayerTime;
import com.masjidapp.util.HijriDates;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class MemberPrayerTimeHijriTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 6);

    @Test
    void formatsUmmAlQuraDate() {
        assertThat(HijriDates.format(DAY)).isEqualTo("26 Jumada II 1448");
        assertThat(HijriDates.format(null)).isNull();
    }

    @Test
    void fillsInHijriWhenTimetableHasNone() {
        PrayerTime row = new PrayerTime();
        row.setDate(DAY);
        row.setHijriDate(null);

        MemberPrayerTimeResponse response = MemberPrayerTimeResponse.fromEntity(row);

        assertThat(response.getHijriDate()).isEqualTo("26");
        assertThat(response.getHijriDay()).isEqualTo("26 Jumada II 1448");
    }

    @Test
    void keepsTheMasjidsOwnHijri() {
        PrayerTime row = new PrayerTime();
        row.setDate(DAY);
        row.setHijriDate("25 Jumada II 1448");

        MemberPrayerTimeResponse response = MemberPrayerTimeResponse.fromEntity(row);

        assertThat(response.getHijriDay()).isEqualTo("25 Jumada II 1448");
    }
}
