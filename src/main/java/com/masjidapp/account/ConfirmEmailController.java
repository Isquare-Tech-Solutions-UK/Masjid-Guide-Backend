package com.masjidapp.account;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public: opened from the link in the "confirm your new email" message. */
@RestController
@RequestMapping("/admin/auth")
@RequiredArgsConstructor
@Tag(name = "Admin Auth")
public class ConfirmEmailController {

    private final AccountService service;

    @PostMapping("/confirm-email")
    @Operation(summary = "Confirm a new email", description = "The new address becomes the sign-in email; the old one is told.")
    public ResponseEntity<ApiResponse<Void>> confirm(@Valid @RequestBody AccountRequests.ConfirmEmail body) {
        service.confirmEmail(body.token());
        return ResponseEntity.ok(ApiResponse.success(null));
    }
}
