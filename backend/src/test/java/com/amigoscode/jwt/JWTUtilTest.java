package com.amigoscode.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JWTUtilTest {

    private static final String SECRET =
            "foobar_123456789_foobar_123456789_foobar_123456789_foobar_123456789";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    private final JWTUtil underTest = new JWTUtil(SECRET);

    @Test
    void issuedTokenCarriesSubjectIssuerScopesAndExpiry() {
        String token = underTest.issueToken("alex@amigoscode.com", "ROLE_USER");

        // parse it independently with the jjwt 0.12+ API, as the notification-service would
        Claims claims = Jwts.parser().verifyWith(KEY).build().parseSignedClaims(token).getPayload();
        assertThat(claims.getSubject()).isEqualTo("alex@amigoscode.com");
        assertThat(claims.getIssuer()).isEqualTo("https://amigoscode.com");
        assertThat(claims.get("scopes", List.class)).containsExactly("ROLE_USER");
        assertThat(claims.getExpiration()).isAfter(Date.from(Instant.now().plusSeconds(14 * 24 * 3600)));
    }

    @Test
    void tokenIsSignedWithHs256() {
        String token = underTest.issueToken("alex@amigoscode.com");

        String algorithm = Jwts.parser().verifyWith(KEY).build()
                .parseSignedClaims(token).getHeader().getAlgorithm();
        assertThat(algorithm).isEqualTo("HS256");
    }

    @Test
    void getSubjectReturnsTheSubject() {
        String token = underTest.issueToken("jamila@amigoscode.com", List.of("ROLE_USER"));

        assertThat(underTest.getSubject(token)).isEqualTo("jamila@amigoscode.com");
    }

    @Test
    void tokenIsValidOnlyForItsOwnUser() {
        String token = underTest.issueToken("alex@amigoscode.com");

        assertThat(underTest.isTokenValid(token, "alex@amigoscode.com")).isTrue();
        assertThat(underTest.isTokenValid(token, "someone.else@amigoscode.com")).isFalse();
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        JWTUtil otherIssuer = new JWTUtil("another_secret_another_secret_another_secret_1234");
        String forged = otherIssuer.issueToken("alex@amigoscode.com");

        assertThatThrownBy(() -> underTest.getSubject(forged))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        String expired = Jwts.builder()
                .subject("alex@amigoscode.com")
                .issuedAt(Date.from(Instant.now().minusSeconds(120)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(KEY, Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> underTest.isTokenValid(expired, "alex@amigoscode.com"))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void secretShorterThan256BitsIsRefused() {
        // HMAC-SHA keys must be at least 256 bits; jjwt enforces it (RFC 7518)
        assertThatThrownBy(() -> new JWTUtil("too-short"))
                .isInstanceOf(io.jsonwebtoken.security.WeakKeyException.class);
    }
}
