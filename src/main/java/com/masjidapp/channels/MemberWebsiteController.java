package com.masjidapp.channels;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The masjid website asks this first: is it on, which look, which parts show. */
@RestController
@RequestMapping("/member/website")
@RequiredArgsConstructor
@Tag(name = "Member Website", description = "Settings the masjid website draws itself with")
@SecurityRequirement(name = "apiKeyAuth")
public class MemberWebsiteController {

    private final ChannelsService channelsService;

    @GetMapping
    @Operation(summary = "Website settings",
            description = "When enabled is false the website shows a simple page with the masjid's name.")
    public ResponseEntity<ApiResponse<MemberWebsite>> website() {
        return ResponseEntity.ok(ApiResponse.success(channelsService.memberWebsite()));
    }
}
