package com.amigoscode.assistant.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.springframework.security.config.Customizer.withDefaults;

/**
 * Copied from notification-service on purpose: this service does not issue tokens either.
 * It is an OAuth2 Resource Server that trusts the HMAC-signed JWTs issued by the backend
 * (amigoscode-api), using the shared secret.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable) // stateless API, no cookies
                .cors(withDefaults())                   // uses the CorsConfigurationSource bean below
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        // the tutorial HTML that citations link to (the corpus itself, public course material)
                        .requestMatchers(HttpMethod.GET, "/tutorial/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    /**
     * The backend signs with {@code Keys.hmacShaKeyFor(secret.getBytes())} and explicitly
     * {@code Jwts.SIG.HS256}. Careful: WITHOUT an explicit algorithm jjwt picks one from the key
     * length - the default secret is 67 bytes (>= 64), so it would choose HS512. Spring's decoder
     * only accepts the algorithm configured here ({@code jwt.mac-algorithm}, default HS256);
     * any mismatch rejects every token.
     */
    @Bean
    JwtDecoder jwtDecoder(JwtProperties props) {
        MacAlgorithm algorithm = MacAlgorithm.from(props.macAlgorithm());
        if (algorithm == null) {
            throw new IllegalArgumentException("Unsupported jwt.mac-algorithm: " + props.macAlgorithm());
        }
        var key = new SecretKeySpec(props.secret().getBytes(StandardCharsets.UTF_8), algorithm.getName());
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(algorithm)
                .build();

        OAuth2TokenValidator<Jwt> validator = props.issuer() == null || props.issuer().isBlank()
                ? JwtValidators.createDefault()                       // exp/nbf only
                : JwtValidators.createDefaultWithIssuer(props.issuer());
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validator));
        return decoder;
    }

    /**
     * The backend puts roles in a "scopes" claim (not the standard "scope"/"scp"),
     * so map that claim to authorities as-is.
     */
    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        var authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("scopes");
        authorities.setAuthorityPrefix("");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(CorsProperties props) {
        var config = new CorsConfiguration();
        config.setAllowedOrigins(props.allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("Authorization"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
