package com.ikonicit.resource.tracker.security;

import com.ikonicit.resource.tracker.repository.ResourceRepository;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String[] ALL_ROLES = {"ADMIN", "HR", "MANAGER", "EMPLOYEE"};
    private static final String[] STAFF = {"ADMIN", "HR", "MANAGER"};

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtService jwtService,
                                                   ResourceRepository resourceRepository,
                                                   CorsConfigurationSource corsConfigurationSource) throws Exception {
        http
                .csrf(csrf -> csrf.disable())            // stateless Bearer-token API, no cookies
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .headers(h -> h
                        .frameOptions(f -> f.deny())
                        .httpStrictTransportSecurity(s -> s.includeSubDomains(true).maxAgeInSeconds(31536000))
                        .referrerPolicy(r -> r.policy(ReferrerPolicy.NO_REFERRER))
                        .contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; frame-ancestors 'none'")))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> writeJson(res, 401, "Authentication required"))
                        .accessDeniedHandler((req, res, ex) -> writeJson(res, 403, "Access denied")))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()

                        // ---- public: login, password-reset OTP, public job page, candidate apply ----
                        .requestMatchers(HttpMethod.POST, "/api/v1/user/login",
                                "/api/v1/user/sendOtp", "/api/v1/user/verifyOtp",
                                "/api/v1/user/forgotPassword").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/apply/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/apply/track").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/openings/public/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/vendor/openings").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/vendor/apply").permitAll()

                        //  first login: email verification (limited token)
                        .requestMatchers(HttpMethod.POST, "/api/v1/user/email/send",
                                "/api/v1/user/email/verify").hasRole("EMAIL_VERIFY")

                        // first-login password change (token with default password)
                        .requestMatchers(HttpMethod.POST, "/api/v1/user/setNewPassword")
                        .hasAnyRole("ADMIN", "HR", "MANAGER", "EMPLOYEE", "PASSWORD_CHANGE")

                        // candidates (everything else under /api/public/apply is NOT public)
                        .requestMatchers(HttpMethod.DELETE, "/api/public/apply/delete/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/public/apply/restore/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/public/apply/deleted",
                                "/api/public/apply/deleted/*").hasRole("ADMIN")
                        .requestMatchers("/api/public/apply/**").hasAnyRole(STAFF)
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/vendor/delete/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/vendor/restore/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/vendor/deleted").hasRole("ADMIN")
                        .requestMatchers("/api/v1/vendor/**").hasAnyRole(STAFF)

                        // openings
                        .requestMatchers(HttpMethod.GET, "/api/v1/openings/all").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/openings/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/openings/restore/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/openings").hasAnyRole("ADMIN", "HR")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/openings").hasAnyRole("ADMIN", "HR")
                        .requestMatchers("/api/v1/openings/**").hasAnyRole(ALL_ROLES)

                        //  users / resources
                        .requestMatchers(HttpMethod.POST, "/api/v1/resource/upload").hasAnyRole("ADMIN", "HR")
                        .requestMatchers(HttpMethod.POST, "/api/v1/resource/*/welcome-email").hasAnyRole("ADMIN", "HR")
                        .requestMatchers(HttpMethod.POST, "/api/v1/resource/sendEmail").hasAnyRole("ADMIN", "HR")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/resource/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/resource/restore/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/resource/list",
                                "/api/v1/resource/getAllResourcesByManagerId/*").hasAnyRole(STAFF)

                        //  internship / offer-letter PDFs
                        .requestMatchers("/api/v1/pdf/**").hasAnyRole("ADMIN", "HR")

                        //  single-opening dashboard: staff only
                        .requestMatchers(HttpMethod.GET, "/api/v1/dashboard/opening/*").hasAnyRole(STAFF)

                        // user report: admin only
                        .requestMatchers(HttpMethod.GET, "/api/v1/dashboard/user/*").hasRole("ADMIN")

                        // Notification Center (user activity): admins only
                        .requestMatchers("/api/v1/activity/**").hasRole("ADMIN")

                        // operations / docs
                        .requestMatchers("/actuator/**", "/v3/api-docs/**",
                                "/swagger-ui/**", "/swagger-ui.html").hasRole("ADMIN")

                        // default: any signed-in user (a "password change only" token is NOT enough)
                        .anyRequest().hasAnyRole(ALL_ROLES))
                .addFilterBefore(new JwtAuthFilter(jwtService, resourceRepository),
                        UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.security.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setExposedHeaders(List.of("Content-Disposition"));
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private static void writeJson(HttpServletResponse res, int status, String message) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message + "\"}");
    }
}