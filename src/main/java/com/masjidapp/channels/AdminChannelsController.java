package com.masjidapp.channels;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** My Masjid → App, website & TV. */
@RestController
@RequestMapping("/admin/channels")
@RequiredArgsConstructor
@Tag(name = "Admin Channels", description = "The masjid's app, website and Masjid TV")
@SecurityRequirement(name = "bearerAuth")
public class AdminChannelsController {

    private final ChannelsService channelsService;

    @GetMapping
    @Operation(summary = "App, website & TV overview")
    public ResponseEntity<ApiResponse<ChannelsOverview>> overview() {
        return ResponseEntity.ok(ApiResponse.success(channelsService.overview()));
    }

    @PutMapping("/app")
    @Operation(summary = "Change the app's name and brand colour")
    public ResponseEntity<ApiResponse<ChannelsOverview>> updateApp(@Valid @RequestBody AppSettingsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(channelsService.updateApp(request)));
    }

    @PutMapping("/app/share")
    @Operation(summary = "Change the store links and the default share message")
    public ResponseEntity<ApiResponse<ChannelsOverview>> updateShare(@Valid @RequestBody ShareSettingsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(channelsService.updateShare(request)));
    }
}
