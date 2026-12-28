package com.amigoscode.notification.support;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static java.time.temporal.ChronoUnit.DAYS;

/**
 * Issues tokens exactly like the backend's JWTUtil (jjwt 0.13): same secret, same
 * {@code Keys.hmacShaKeyFor(secret.getBytes())}, same claims, same explicit {@code Jwts.SIG.HS256}.
 */
public final class BackendJwt {

    public static final String SECRET =
            "foobar_123456789_foobar_123456789_foobar_123456789_foobar_123456789";
    public static final String ISSUER = "https://amigoscode.com";

    private BackendJwt() {
    }

    public static SecretKey signingKey(String secret) {
        return Keys.hmacShaKeyFor(secret.getBytes());
    }

    public static String issueToken(String subject, List<String> scopes) {
        return Jwts.builder()
                .claims(Map.of("scopes", scopes))
                .subject(subject)
                .issuer(ISSUER)
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plus(15, DAYS)))
                .signWith(signingKey(SECRET), Jwts.SIG.HS256)
                .compact();
    }
}
