package com.masjidapp.tv;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Called by a masjid TV before it knows its masjid. Needs the member API key, no masjid. */
@RestController
@RequestMapping("/member/tv/pairing")
@RequiredArgsConstructor
@Tag(name = "TV pairing", description = "A masjid TV pairs with its masjid using a short code")
@SecurityRequirement(name = "apiKeyAuth")
public class MemberTvPairingController {

    public static final String POLL_TOKEN_HEADER = "X-Pairing-Token";

    private final TvPairingService pairingService;

    @Operation(summary = "Start pairing",
            description = "Returns a 6-character code for the TV to show, and a secret poll token. The code lasts 10 minutes.")
    @PostMapping
    public ResponseEntity<ApiResponse<TvPairingService.Started>> start() {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(pairingService.start()));
    }

    @Operation(summary = "Pairing status",
            description = "Send the poll token in X-Pairing-Token. Answers paired=false until an admin enters the code, "
                    + "then paired=true with the masjid. 404 once the code has expired.")
    @GetMapping("/status")
    public ResponseEntity<ApiResponse<TvPairingService.Status>> status(
            @RequestHeader(value = POLL_TOKEN_HEADER, required = false) String pollToken) {
        return ResponseEntity.ok(ApiResponse.success(pairingService.status(pollToken)));
    }
}
