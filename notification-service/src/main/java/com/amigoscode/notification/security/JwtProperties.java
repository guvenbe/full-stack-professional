package com.amigoscode.notification.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param secret       shared HMAC secret - MUST be the same string the backend signs with
 * @param macAlgorithm HS256 / HS384 / HS512 - must match the "alg" the backend's tokens carry
 * @param issuer       expected "iss" claim (optional - blank disables the check)
 */
@ConfigurationProperties(prefix = "jwt")
public record JwtProperties(String secret, String macAlgorithm, String issuer) {
}
