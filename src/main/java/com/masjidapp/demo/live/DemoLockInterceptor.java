package com.masjidapp.demo.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.exception.GlobalExceptionHandler.ErrorDetails;
import com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse;
import com.masjidapp.exception.GlobalExceptionHandler.Meta;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * The shared demo login can change the masjid's content, but not the login
 * itself, who else can sign in, or where money goes.
 */
@Configuration
@RequiredArgsConstructor
public class DemoLockInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    record Rule(HttpMethod method, String pattern) {
    }

    static final List<Rule> LOCKED = List.of(
            new Rule(HttpMethod.PUT, "/admin/account/details"),
            new Rule(HttpMethod.PUT, "/admin/account/password"),
            new Rule(HttpMethod.POST, "/admin/account/admins/**"),
            new Rule(HttpMethod.DELETE, "/admin/account/admins/**"),
            new Rule(HttpMethod.PUT, "/admin/account/admins/**"),
            new Rule(HttpMethod.PUT, "/admin/settings/stripe/**"),
            new Rule(HttpMethod.POST, "/admin/settings/stripe/**"),
            new Rule(HttpMethod.DELETE, "/admin/settings/stripe/**"));

    static final String MESSAGE = "This is turned off in the live demo.";

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private final LiveDemoProperties properties;
    private final ObjectMapper objectMapper;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/admin/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!properties.enabled()) return true;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !properties.isDemoEmail(auth.getName())) return true;
        String path = request.getServletPath();
        boolean locked = LOCKED.stream().anyMatch(r -> r.method().matches(request.getMethod()) && MATCHER.match(r.pattern(), path));
        if (!locked) return true;
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), ErrorResponse.builder()
                .error(ErrorDetails.builder().code("DEMO_LOCKED").message(MESSAGE).build())
                .meta(Meta.now())
                .build());
        return false;
    }
}
