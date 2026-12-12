package com.masjidapp.plans;

import com.masjidapp.exception.MARequestException;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Checking and describing changes to what a plan includes. */
class PlanServiceTest {

    private static Map<String, Object> starter() {
        Map<String, Object> f = new HashMap<>();
        f.put("product.app", true);
        f.put("tv.screens", 3);
        f.put("announcements.per_month", null);
        return PlanService.normalised(f);
    }

    @Test
    void everyFeatureIsPresentAndAMissingOneIsOff() {
        Map<String, Object> f = starter();
        assertThat(f).hasSize(PlanFeature.values().length);
        assertThat(f.get("product.pages")).isEqualTo(false);
        assertThat(f.get("storage.gb")).isEqualTo(0);
        assertThat(f).containsEntry("announcements.per_month", null);
    }

    @Test
    void changesAreMergedAndKeysLeftOutKeepTheirValue() {
        Map<String, Object> changes = new HashMap<>();
        changes.put("donations.in_app", true);
        changes.put("tv.screens", null);
        Map<String, Object> merged = PlanService.merge(starter(), changes);
        assertThat(merged.get("donations.in_app")).isEqualTo(true);
        assertThat(merged).containsEntry("tv.screens", null);
        assertThat(merged.get("product.app")).isEqualTo(true);
    }

    @Test
    void wrongKeysAndValuesAreRefused() {
        assertThatThrownBy(() -> PlanService.merge(starter(), Map.of("tv.wallpaper", true)))
                .isInstanceOf(MARequestException.class);
        assertThatThrownBy(() -> PlanService.merge(starter(), Map.of("product.app", "yes")))
                .isInstanceOf(MARequestException.class);
        assertThatThrownBy(() -> PlanService.merge(starter(), Map.of("tv.screens", -1)))
                .isInstanceOf(MARequestException.class);
        assertThatThrownBy(() -> PlanService.merge(starter(), Map.of("tv.screens", 2.5)))
                .isInstanceOf(MARequestException.class);
    }

    @Test
    void theSummarySaysWhatChanged() {
        Map<String, Object> after = PlanService.merge(starter(), Map.of("donations.in_app", true, "tv.screens", 5));
        assertThat(PlanService.summary("Starter", starter(), after))
                .isEqualTo("Turned on Giving in the app · Set TV screens to 5 on the Starter plan");
        assertThat(PlanService.summary("Starter", starter(), starter())).isNull();
    }

    @Test
    void unknownPlansCountAsFree() {
        assertThat(PlanService.keyOf(" Pro ")).isEqualTo("pro");
        assertThat(PlanService.keyOf("gold")).isEqualTo("free");
        assertThat(PlanService.keyOf(null)).isEqualTo("free");
    }
}
