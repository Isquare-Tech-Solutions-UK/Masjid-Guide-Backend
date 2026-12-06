package com.masjidapp.local;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** masjidguide.com "Local businesses — coming soon" (01.18, 01.19). Public: no API key and no masjid. */
@RestController
@RequestMapping("/public/local-businesses")
@RequiredArgsConstructor
@Tag(name = "Public local businesses", description = "Hear when local businesses opens")
public class PublicLocalBusinessController {

    private final LocalBusinessInterestService service;

    @Operation(summary = "Keep me posted", description = "Saves the details and emails the team.")
    @PostMapping("/interest")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> interest(@Valid @RequestBody LocalBusinessInterestRequest r) {
        service.register(r);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(Map.of("ok", true)));
    }
}
