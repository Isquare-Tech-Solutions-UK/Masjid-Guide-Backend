package com.masjidapp.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginRequest {

    /** Email, or the username our team gave the admin in the MG Console. */
    @NotBlank(message = "Email or username is required")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 8, message = "Password must be at least 8 characters")
    private String password;


    /**
     * Which masjid to sign in to. Only needed on the shared console when the
     * admin belongs to more than one (the first attempt answers 409
     * MASJID_CHOICE_REQUIRED with the list).
     */
    private java.util.UUID masjidId;
}
