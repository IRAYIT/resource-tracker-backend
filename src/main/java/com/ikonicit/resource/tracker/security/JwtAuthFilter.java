package com.ikonicit.resource.tracker.security;

import com.ikonicit.resource.tracker.entity.Resource;
import com.ikonicit.resource.tracker.repository.ResourceRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Reads "Authorization: Bearer <token>", validates it and loads the user from the
 * database. Deliberately NOT a @Component: it is added to the security chain only,
 * so Spring Boot does not register it a second time as a plain servlet filter.
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final ResourceRepository resourceRepository;

    public JwtAuthFilter(JwtService jwtService, ResourceRepository resourceRepository) {
        this.jwtService = jwtService;
        this.resourceRepository = resourceRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {

        String header = request.getHeader("Authorization");

        if (header != null && header.startsWith("Bearer ")
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                Claims claims = jwtService.parse(header.substring(7).trim());
                Integer id = Integer.valueOf(claims.getSubject());
                String scope = claims.get("scope", String.class);

                Resource user = resourceRepository.findById(id).orElse(null);

                if (user != null
                        && user.getPermission() != null
                        && !"TERMINATED".equalsIgnoreCase(user.getStatus())) {

                    String role;
                    if (JwtService.SCOPE_PASSWORD.equals(scope)) {
                        role = "ROLE_PASSWORD_CHANGE";
                    } else if (JwtService.SCOPE_VERIFY_EMAIL.equals(scope)) {
                        role = "ROLE_EMAIL_VERIFY";
                    } else if (JwtService.SCOPE_FULL.equals(scope)) {
                        role = roleFor(user.getPermission().getId());
                    } else {
                        role = null;
                    }

                    if (role != null) {
                        AuthUser principal = new AuthUser(
                                user.getId(), user.getPermission().getId(), user.getEmail(), scope);
                        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                                principal, null, List.of(new SimpleGrantedAuthority(role)));
                        auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    }
                }
            } catch (JwtException | IllegalArgumentException e) {
                // invalid / expired / malformed token: stay unauthenticated -> 401 on protected URLs
            }
        }

        chain.doFilter(request, response);
    }

    private static String roleFor(Integer permissionId) {
        if (permissionId == null) {
            return null;
        }
        return switch (permissionId) {
            case 1 -> "ROLE_ADMIN";
            case 2 -> "ROLE_HR";
            case 3 -> "ROLE_MANAGER";
            case 4 -> "ROLE_EMPLOYEE";
            default -> null;
        };
    }
}