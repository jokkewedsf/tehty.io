package com.erp.backend.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.erp.backend.enums.Role;
import com.erp.backend.platform.PlatformAdmins;
import com.erp.backend.tenancy.TenantScopeFilter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import com.erp.backend.repositories.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Value("${CORS_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:3001,http://localhost:3002}")
    private String allowedOrigins;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   UserJwtAuthenticationConverter jwtAuthenticationConverter,
                                                   com.erp.backend.publicapi.ApiKeys apiKeys) throws Exception {
        http
            // Requests authenticate with a bearer token in the Authorization header, never a cookie,
            // so a cross-site request cannot carry credentials and CSRF tokens are not needed.
            .csrf(csrf -> csrf.disable())
            .cors(Customizer.withDefaults())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/error", "/api/auth/login", "/api/auth/signup",
                    "/api/auth/health", "/api/auth/tenant", "/api/auth/demo", "/api/auth/invites/**", "/api/portal/**", "/api/openapi.json",
                    "/api/calendar/ics/**", "/api/calendar/oauth/**").permitAll()
                .requestMatchers("/api/admin/**").hasRole("OWNER")
                .requestMatchers("/api/platform/**").hasAuthority(PlatformAdmins.ROLE)
                // Read-only users may look but never change anything.
                .requestMatchers(SecurityConfig::isWrite).access((authentication, context) ->
                    new AuthorizationDecision(isAuthenticated(authentication.get()) && !isReadOnly(authentication.get())))
                .requestMatchers("/api/**").authenticated()
                .requestMatchers("/actuator/**").hasRole("OWNER")
                // Everything else is the bundled website (HTML, scripts, fonts): public by design.
                .anyRequest().permitAll())
            .exceptionHandling(errors -> errors.accessDeniedHandler((request, response, denied) -> {
                Authentication user = SecurityContextHolder.getContext().getAuthentication();
                String message = user != null && isReadOnly(user)
                    ? "Sinulla on lukuoikeus, joten et voi muuttaa tietoja."
                    : "Sinulla ei ole oikeutta tähän toimintoon.";
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"message\":\"" + message + "\"}");
            }))
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
            // Tells the database which company's rows this request may see (row-level security).
            .addFilterBefore(new com.erp.backend.publicapi.ApiKeyFilter(apiKeys), BearerTokenAuthenticationFilter.class)
            .addFilterAfter(new TenantScopeFilter(), BearerTokenAuthenticationFilter.class);

        return http.build();
    }

    /** Owner includes office, office includes technician; read-only reads what the office reads. */
    @Bean
    static RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.fromHierarchy("""
            ROLE_OWNER > ROLE_OFFICE
            ROLE_READ_ONLY > ROLE_OFFICE
            ROLE_OFFICE > ROLE_TECHNICIAN
            """);
    }

    private static boolean isWrite(HttpServletRequest request) {
        String method = request.getMethod();
        return request.getRequestURI().startsWith(request.getContextPath() + "/api/")
            && !("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method));
    }

    private static boolean isAuthenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
            && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static boolean isReadOnly(Authentication authentication) {
        return authentication.getAuthorities().stream()
            .anyMatch(authority -> ("ROLE_" + Role.READ_ONLY.name()).equals(authority.getAuthority()));
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        // The native apps (Capacitor) load the web app from these origins and call the company's API.
        List<String> origins = new java.util.ArrayList<>(List.of("capacitor://localhost", "https://localhost", "http://localhost"));
        Arrays.stream(allowedOrigins.split(",")).map(String::trim).filter(origin -> !origin.isBlank()).forEach(origins::add);
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Request-Id"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public UserDetailsService userDetailsService(UserRepository userRepository) {
        return username -> userRepository.findWithTenantByEmail(username)
            .map(user -> user)
            .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }
}
