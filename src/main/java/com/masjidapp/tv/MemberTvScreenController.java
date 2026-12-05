package com.masjidapp.tv;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A paired TV checks in so the admin can see it's online, and learns its theme and any emergency message. */
@RestController
@RequestMapping("/member/tv")
@RequiredArgsConstructor
@Tag(name = "Member TV", description = "Masjid TV screens")
@SecurityRequirement(name = "apiKeyAuth")
public class MemberTvScreenController {

    /** The poll token the TV paired with; it keeps it as its screen token. */
    public static final String SCREEN_TOKEN_HEADER = "X-Screen-Token";

    private final TvPairingService pairingService;

    @Operation(summary = "Screen check-in",
            description = "Send every 10 seconds with X-Masjid-Id and the pairing poll token in X-Screen-Token. "
                    + "Answers the screen's name, colour theme, what to show and any emergency message. "
                    + "404 means the screen was removed: show a pairing code again.")
    @PostMapping("/heartbeat")
    public ResponseEntity<ApiResponse<TvDisplayService.ScreenDisplay>> heartbeat(
            @RequestHeader(value = SCREEN_TOKEN_HEADER, required = false) String screenToken) {
        return ResponseEntity.ok(ApiResponse.success(pairingService.heartbeat(screenToken)));
    }
}
