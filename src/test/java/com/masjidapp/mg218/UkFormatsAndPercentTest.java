package com.masjidapp.mg218;

import com.masjidapp.dto.campaign.CampaignDto;
import com.masjidapp.onboarding.SetupSteps;
import com.masjidapp.validation.UkFormats;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class UkFormatsAndPercentTest {

    @Test
    void ukPhones() {
        assertThat(UkFormats.isPhone("020 7946 0000")).isTrue();
        assertThat(UkFormats.isPhone("07700 900123")).isTrue();
        assertThat(UkFormats.isPhone("+44 7700 900123")).isTrue();
        assertThat(UkFormats.isPhone("(01322) 000-000")).isTrue();
        assertThat(UkFormats.isPhone("")).isTrue();
        assertThat(UkFormats.isPhone("12")).isFalse();
        assertThat(UkFormats.isPhone("abc")).isFalse();
        assertThat(UkFormats.isPhone("9600002226")).isFalse();
    }

    @Test
    void ukPostcodes() {
        assertThat(UkFormats.isPostcode("SW1A 1AA")).isTrue();
        assertThat(UkFormats.isPostcode("da1 1de")).isTrue();
        assertThat(UkFormats.isPostcode("M1 1AE")).isTrue();
        assertThat(UkFormats.isPostcode("ABCDEFG")).isFalse();
        assertThat(UkFormats.normalizePostcode(" sw1a1aa ")).isEqualTo("SW1A 1AA");
    }

    @Test
    void percentRaisedRoundsDownOnce() {
        assertThat(CampaignDto.percentRaised(new BigDecimal("350"), new BigDecimal("4500"))).isEqualTo(7);
        assertThat(CampaignDto.percentRaised(new BigDecimal("4499"), new BigDecimal("4500"))).isEqualTo(99);
        assertThat(CampaignDto.percentRaised(new BigDecimal("9000"), new BigDecimal("4500"))).isEqualTo(100);
        assertThat(CampaignDto.percentRaised(BigDecimal.TEN, null)).isNull();
    }

    @Test
    void theLastSetUpStepNamesOnlyTheMasjidsProducts() {
        assertThat(SetupSteps.channelsLabel(true, true, true)).isEqualTo("Application, Pages & Screens");
        assertThat(SetupSteps.channelsLabel(false, true, true)).isEqualTo("Pages & Screens");
        assertThat(SetupSteps.all(false, true, false)).extracting(SetupSteps.Step::key)
                .containsExactly("password", "details", "prayer", "donations", "channels");
    }
}
