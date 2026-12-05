package com.masjidapp.home;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/home")
@RequiredArgsConstructor
@Tag(name = "Admin Home", description = "The numbers on the admin Home page")
@SecurityRequirement(name = "bearerAuth")
public class AdminHomeController {

    private final HomeSummaryService homeSummaryService;

    @Operation(summary = "Home summary",
            description = "Donations this month, last month and per day for the last 30 days; upcoming events; "
                    + "and the share of installs that open an announcement within 24 hours of its push.")
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<HomeSummaryResponse>> summary() {
        return ResponseEntity.ok(ApiResponse.success(homeSummaryService.summary()));
    }
}
