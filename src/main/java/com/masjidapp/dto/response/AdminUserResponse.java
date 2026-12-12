package com.masjidapp.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.masjidapp.entity.AdminRole;
import com.masjidapp.entity.AdminUser;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminUserResponse {

    @JsonProperty("id")
    private UUID id;

    @JsonProperty("username")
    private String username;

    @JsonProperty("email")
    private String email;

    @JsonProperty("fullName")
    private String fullName;

    @JsonProperty("role")
    private AdminRole role;

    @JsonProperty("lastLoginAt")
    private LocalDateTime lastLoginAt;

    @JsonProperty("createdAt")
    private LocalDateTime createdAt;

    /** Owner or admin of the masjid this session is for (MG-223). Owners alone change Stripe, bank details and admins. */
    private com.masjidapp.entity.MasjidRole masjidRole;

    /** True while they sign in with a temporary password: they should choose their own. */
    private boolean mustChangePassword;

    /** The first-sign-in onboarding; null when it was never offered to them. */
    private OnboardingView onboarding;

    /** Where they are in the first-sign-in onboarding (MG Dashboard 13). */
    public record OnboardingView(String status, int step, boolean donationsLater) {

        public static OnboardingView of(AdminUser admin) {
            return admin.getOnboardingStatus() == null ? null
                    : new OnboardingView(admin.getOnboardingStatus(), admin.getOnboardingStep(),
                    admin.isOnboardingDonationsLater());
        }
    }

    /**
     * Convert AdminUser entity to AdminUserResponse DTO
     */
    public static AdminUserResponse fromEntity(AdminUser adminUser) {
        return AdminUserResponse.builder()
                .id(adminUser.getId())
                .username(adminUser.getUsername())
                .email(adminUser.getEmail())
                .fullName(adminUser.getFullName())
                .mustChangePassword(adminUser.isMustChangePassword())
                .onboarding(OnboardingView.of(adminUser))
                .role(adminUser.getRole())
                .lastLoginAt(adminUser.getLastLoginAt())
                .createdAt(adminUser.getCreatedAt())
                .build();
    }

}
