package com.masjidapp.security;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.repository.AdminUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    public static final String PLATFORM_STAFF_AUTHORITY = "ROLE_PLATFORM_STAFF";

    private final AdminUserRepository adminUserRepository;
    private final AuthRequestContainer authRequestContainer;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        AdminUser adminUser = adminUserRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found with email: " + email));

        authRequestContainer.setAdminUser(adminUser);

        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + adminUser.getRole().name()));
        if (adminUser.isPlatformStaff()) {
            // Only honoured with a staff token: JwtAuthenticationFilter drops it otherwise.
            authorities.add(new SimpleGrantedAuthority(PLATFORM_STAFF_AUTHORITY));
        }

        return new User(
                adminUser.getEmail(),
                adminUser.getPasswordHash(),
                adminUser.isActive(),
                true, // accountNonExpired
                true, // credentialsNonExpired
                true, // accountNonLocked
                authorities);
    }

}
