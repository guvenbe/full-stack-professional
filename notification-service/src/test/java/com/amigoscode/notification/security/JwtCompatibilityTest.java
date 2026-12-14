package com.amigoscode.notification.security;

import com.amigoscode.notification.support.BackendJwt;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static java.time.temporal.ChronoUnit.DAYS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract test between the two services: a token minted by jjwt exactly like the
 * backend's JWTUtil must be accepted by OUR Spring Security JwtDecoder (built by the real
 * SecurityConfig, with the same defaults as application.yml).
 */
class JwtCompatibilityTest {

    private final JwtDecoder decoder = new SecurityConfig().jwtDecoder(
            new JwtProperties(BackendJwt.SECRET, "HS256", BackendJwt.ISSUER));

    private static String algOf(String token) {
        return new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
    }

    @Test
    void decoderAcceptsTokenIssuedLikeTheBackend() {
        String token = BackendJwt.issueToken("jamila@amigoscode.com", List.of("ROLE_USER"));

        Jwt jwt = decoder.decode(token);

        assertThat(algOf(token)).contains("\"alg\":\"HS256\"");
        assertThat(jwt.getSubject()).isEqualTo("jamila@amigoscode.com");
        assertThat(jwt.getIssuer()).hasToString(BackendJwt.ISSUER);
        assertThat(jwt.getClaimAsStringList("scopes")).containsExactly("ROLE_USER");
    }

    @Test
    void withoutExplicitAlgorithmJjwtWouldPickHs512AndOurDecoderWouldRejectIt() {
        // the pitfall: signWith(key) alone chooses the strongest HMAC the key allows
        assertThat(BackendJwt.SECRET.getBytes(StandardCharsets.UTF_8)).hasSize(67); // >= 64 bytes
        String token = Jwts.builder()
                .subject("jamila@amigoscode.com")
                .issuer(BackendJwt.ISSUER)
                .expiration(Date.from(Instant.now().plus(1, DAYS)))
                .signWith(BackendJwt.signingKey(BackendJwt.SECRET))
                .compact();

        assertThat(algOf(token)).contains("\"alg\":\"HS512\"");
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);

        // ...which is exactly what jwt.mac-algorithm=HS512 is for
        JwtDecoder hs512Decoder = new SecurityConfig().jwtDecoder(
                new JwtProperties(BackendJwt.SECRET, "HS512", BackendJwt.ISSUER));
        assertThat(hs512Decoder.decode(token).getSubject()).isEqualTo("jamila@amigoscode.com");
    }

    @Test
    void decoderRejectsTokenSignedWithAnotherSecret() {
        String otherSecret = "another_secret_another_secret_another_secret_another_secret_12345";
        String token = Jwts.builder()
                .subject("mallory")
                .issuer(BackendJwt.ISSUER)
                .expiration(Date.from(Instant.now().plus(1, DAYS)))
                .signWith(Keys.hmacShaKeyFor(otherSecret.getBytes()), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void decoderRejectsExpiredToken() {
        String token = Jwts.builder()
                .subject("jamila@amigoscode.com")
                .issuer(BackendJwt.ISSUER)
                .issuedAt(Date.from(Instant.now().minus(20, DAYS)))
                .expiration(Date.from(Instant.now().minus(5, DAYS)))
                .signWith(BackendJwt.signingKey(BackendJwt.SECRET), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void decoderRejectsWrongIssuer() {
        String token = Jwts.builder()
                .subject("jamila@amigoscode.com")
                .issuer("https://not-amigoscode.com")
                .expiration(Date.from(Instant.now().plus(1, DAYS)))
                .signWith(BackendJwt.signingKey(BackendJwt.SECRET), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void unknownAlgorithmFailsFastAtStartup() {
        assertThatThrownBy(() -> new SecurityConfig().jwtDecoder(
                new JwtProperties(BackendJwt.SECRET, "RS256", null)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
