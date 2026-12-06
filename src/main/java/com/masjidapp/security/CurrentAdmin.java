package com.masjidapp.security;

import com.masjidapp.entity.AdminUser;
import com.masjidapp.repository.AdminUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** The admin making the current request (the token's subject is their email), for "last changed by" labels. */
@Component
@RequiredArgsConstructor
public class CurrentAdmin {

    private final SecurityUtil securityUtil;
    private final AdminUserRepository adminUserRepository;

    /** The signed-in admin's full name, or null outside an admin request. */
    public String name() {
        String email = securityUtil.getUserName();
        if (email == null || email.isBlank()) {
            return null;
        }
        return adminUserRepository.findByEmail(email).map(AdminUser::getFullName).orElse(null);
    }
}
