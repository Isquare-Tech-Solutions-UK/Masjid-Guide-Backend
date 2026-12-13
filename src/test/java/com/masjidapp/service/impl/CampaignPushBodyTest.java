package com.masjidapp.service.impl;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CampaignPushBodyTest {

    @Test
    void aShortDescriptionIsTheWholeBody() {
        assertThat(CampaignServiceImpl.pushBody("<p>Help us fix the  roof.</p>")).isEqualTo("Help us fix the roof.");
    }

    @Test
    void aLongDescriptionIsCutAtAWord() {
        String body = CampaignServiceImpl.pushBody("word ".repeat(60));
        assertThat(body).endsWith("word…");
        assertThat(body.length()).isLessThanOrEqualTo(CampaignServiceImpl.PUSH_BODY_LIMIT + 1);
    }

    @Test
    void noDescriptionStillSaysWhatToDo() {
        assertThat(CampaignServiceImpl.pushBody(null)).isEqualTo("Tap to read more and donate.");
    }
}
