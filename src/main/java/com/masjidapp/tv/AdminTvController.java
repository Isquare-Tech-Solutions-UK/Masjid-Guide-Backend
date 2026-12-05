package com.masjidapp.tv;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.dto.response.MasjidRef;
import com.masjidapp.tenant.CurrentMasjid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/tv")
@RequiredArgsConstructor
@Tag(name = "Admin TV", description = "Pair masjid TVs")
@SecurityRequirement(name = "bearerAuth")
public class AdminTvController {

    private final TvPairingService pairingService;
    private final CurrentMasjid currentMasjid;
    private final AuthRequestContainer authRequestContainer;

    /** @param name what to call the screen, e.g. Main hall; "Screen N" when left out */
    public record PairRequest(@NotBlank(message = "Enter the code shown on the TV") String code,
                              @Size(max = 40, message = "Keep the name under 40 characters") String name) {
        public PairRequest(String code) {
            this(code, null);
        }
    }

    @Operation(summary = "Pair a TV", description = "Links the TV showing this code to the signed-in admin's masjid.")
    @PostMapping("/pair")
    public ResponseEntity<ApiResponse<MasjidRef>> pair(@Valid @RequestBody PairRequest request) {
        MasjidRef masjid = pairingService.claim(request.code(), currentMasjid.id(),
                authRequestContainer.getAdminUser().getId(), request.name());
        return ResponseEntity.ok(ApiResponse.success(masjid));
    }
}
