package com.masjidapp.jumuah;

import com.fasterxml.jackson.databind.JsonNode;
import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/settings/jumuah")
@RequiredArgsConstructor
@Tag(name = "Admin Prayer Times")
@SecurityRequirement(name = "bearerAuth")
public class AdminJumuahController {

    private final JumuahService jumuahService;

    /** Body and answer: {"slots": [{"khutbah": "13:00", "jamah": "13:30", "label": "English"}]}. */
    public record JumuahSettings(
            @Schema(description = "Up to 5 slots. jamah is required (HH:mm); khutbah and label (at most 40 characters) are optional")
            JsonNode slots) {
    }

    @Operation(summary = "Standing Jumu'ah times",
            description = "The masjid's usual Jumu'ah times, used for any Friday whose timetable row has none.")
    @GetMapping
    public ResponseEntity<ApiResponse<JumuahSettings>> get() {
        return ResponseEntity.ok(ApiResponse.success(new JumuahSettings(jumuahService.standing())));
    }

    @Operation(summary = "Set standing Jumu'ah times",
            description = "Replaces the usual Jumu'ah times. An empty list clears them. Answers with them sorted by Jama'ah time.")
    @PutMapping
    public ResponseEntity<ApiResponse<JumuahSettings>> put(@RequestBody JumuahSettings body) {
        return ResponseEntity.ok(ApiResponse.success(new JumuahSettings(jumuahService.setStanding(body.slots()))));
    }
}
