package com.masjidapp.events;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/admin/settings/event-types")
@RequiredArgsConstructor
@Tag(name = "Admin Events")
@SecurityRequirement(name = "bearerAuth")
public class AdminEventTypeController {

    private final EventTypeService eventTypeService;
    private final com.masjidapp.quicksettings.QuickSettingsService quickSettingsService;

    public record EventTypes(@Schema(description = "At most 10, each at most 20 characters, no two the same") List<String> types) {
    }

    public record NewEventType(@Schema(description = "The type to add, at most 20 characters") String name) {
    }

    @Operation(summary = "Event types", description = "The masjid's event types that are switched on, in order (the event form's Type list). A masjid that never set them gets the defaults.")
    @GetMapping
    public ResponseEntity<ApiResponse<EventTypes>> get() {
        return ResponseEntity.ok(ApiResponse.success(new EventTypes(quickSettingsService.activeEventTypes())));
    }

    @Operation(summary = "Set event types", description = "Replaces the list. An empty list goes back to the defaults. Events keep the type they have.")
    @PutMapping
    public ResponseEntity<ApiResponse<EventTypes>> put(@RequestBody EventTypes body) {
        return ResponseEntity.ok(ApiResponse.success(new EventTypes(eventTypeService.replace(body.types()))));
    }

    @Operation(summary = "Add an event type", description = "Adds one type at the end; 400 when the list already has 10.")
    @PostMapping
    public ResponseEntity<ApiResponse<EventTypes>> add(@RequestBody NewEventType body) {
        return ResponseEntity.ok(ApiResponse.success(new EventTypes(eventTypeService.add(body.name()))));
    }
}
