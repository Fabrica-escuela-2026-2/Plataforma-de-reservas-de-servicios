package com.udea.service_platform.modules.core.config;

import com.udea.service_platform.modules.core.security.AuthenticationManagerFactory;
import com.udea.service_platform.modules.core.security.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                       PasswordEncoder passwordEncoder) {
        return AuthenticationManagerFactory.create(userDetailsService, passwordEncoder);
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http,
                                           CorsConfigurationSource corsConfigurationSource,
                                           @Value("${app.metrics.token:}") String metricsToken) throws Exception {
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .csrf(csrf -> csrf.disable())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e.authenticationEntryPoint(
                    new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                // Rutas públicas de Swagger / OpenAPI
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                .requestMatchers("/api/users/register", "/api/roles", "/api/auth/login", "/api/auth/refresh", "/error").permitAll()
                // Observabilidad: sonda de salud publica (health checks de Render) y metricas
                // opcionamente protegidas con el header X-Metrics-Token (app.metrics.token).
                // El resto de /actuator/** sigue tras la autenticacion.
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/actuator/prometheus").access(metricsAccess(metricsToken))
                .requestMatchers(HttpMethod.GET, "/api/services").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/services").hasRole("PROVEEDOR")
                .requestMatchers(HttpMethod.PUT, "/api/services/**").hasRole("PROVEEDOR")
                .requestMatchers(HttpMethod.PATCH, "/api/services/**").hasRole("PROVEEDOR")
                .requestMatchers(HttpMethod.POST, "/api/categories").hasAnyRole("PROVEEDOR", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/categories").authenticated()
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * Autoriza {@code /actuator/prometheus} sin token cuando {@code app.metrics.token}
     * esta vacio (desarrollo/local); si tiene valor, exige el header {@code X-Metrics-Token}
     * con ese mismo valor (scraper externo o Grafana Cloud contra Render).
     */
    private static AuthorizationManager<RequestAuthorizationContext> metricsAccess(String metricsToken) {
        return (authentication, context) -> {
            if (metricsToken == null || metricsToken.isBlank()) {
                return new AuthorizationDecision(true);
            }
            String provided = context.getRequest().getHeader("X-Metrics-Token");
            return new AuthorizationDecision(metricsToken.equals(provided));
        };
    }

    /**
     * CORS restringido a los orígenes declarados en {@code app.cors.allowed-origins}
     * (variable de entorno {@code CORS_ORIGINS}). No se admite comodín: si la lista
     * está vacía o contiene "*", la aplicación no arranca.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins}") String allowedOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(parseAllowedOrigins(allowedOrigins));
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "Accept"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    static List<String> parseAllowedOrigins(String rawOrigins) {
        if (rawOrigins == null || rawOrigins.isBlank()) {
            throw new IllegalStateException("app.cors.allowed-origins no puede estar vacío");
        }

        List<String> origins = Arrays.stream(rawOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();

        if (origins.isEmpty()) {
            throw new IllegalStateException("app.cors.allowed-origins no puede estar vacío");
        }

        if (origins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalStateException("app.cors.allowed-origins no puede contener comodines (*)");
        }

        return origins;
    }
}
