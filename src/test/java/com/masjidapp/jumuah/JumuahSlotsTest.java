package com.masjidapp.jumuah;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JumuahSlotsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode slots(String json) throws Exception {
        return JumuahSlots.normalise(JSON.readTree(json));
    }

    @Test
    void tidiesAndSortsByJamaah() throws Exception {
        assertThat(slots("[{\"jamah\":\"14:00\",\"label\":\" Arabic \"},{\"khutbah\":\"9:30\",\"jamah\":\"13:00\"}]").toString())
                .isEqualTo("[{\"khutbah\":\"09:30\",\"jamah\":\"13:00\"},{\"jamah\":\"14:00\",\"label\":\"Arabic\"}]");
        assertThat(slots("[{\"begins\":\"12:30\",\"jamah\":\"13:00\"}]").toString())
                .isEqualTo("[{\"khutbah\":\"12:30\",\"jamah\":\"13:00\"}]");
        assertThat(slots("[]")).isNull();
        assertThat(JumuahSlots.normalise(null)).isNull();
    }

    @Test
    void rejectsBadSlots() {
        assertThatThrownBy(() -> slots("{\"jamah\":\"13:00\"}"))
                .hasMessage("Jumu'ah times must be a list of {khutbah, jamah, label}");
        assertThatThrownBy(() -> slots("[{\"khutbah\":\"13:00\"}]")).hasMessage("Jumu'ah 1 Jama'ah is missing");
        assertThatThrownBy(() -> slots("[{\"jamah\":\"1 pm\"}]"))
                .hasMessage("Jumu'ah 1 Jama'ah \"1 pm\" is not a 24-hour time like 13:30");
        assertThatThrownBy(() -> slots("[{\"khutbah\":\"13:40\",\"jamah\":\"13:30\"}]"))
                .hasMessage("Jumu'ah 1 khutbah 13:40 is after its Jama'ah 13:30");
        assertThatThrownBy(() -> slots("[{\"jamah\":\"13:30\"},{\"jamah\":\"13:30\"}]"))
                .hasMessage("Two Jumu'ah times have the same Jama'ah, 13:30");
        assertThatThrownBy(() -> slots("[{\"jamah\":\"12:00\"},{\"jamah\":\"12:30\"},{\"jamah\":\"13:00\"},"
                + "{\"jamah\":\"13:30\"},{\"jamah\":\"14:00\"},{\"jamah\":\"14:30\"}]"))
                .hasMessage("At most 5 Jumu'ah times");
    }
}
