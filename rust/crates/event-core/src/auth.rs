//! Validating the JWTs that the Spring backend issues.
//!
//! The backend (`JWTUtil.java`) signs with **HS256** using the raw UTF-8 bytes
//! of `JWT_SECRET` (`Keys.hmacShaKeyFor(secret.getBytes(UTF_8))`) and sets:
//!
//! ```text
//! sub    = username (email)          iss = "https://amigoscode.com"
//! iat    = now                       exp = now + 15 days
//! scopes = ["ROLE_USER", ...]        (only when issued with scopes)
//! ```
//!
//! HMAC is symmetric: whoever can *verify* can also *sign*, so every service
//! sharing the secret must be trusted. Fine inside one system; across trust
//! boundaries you'd switch to RS256/EdDSA and publish a JWKS.

use std::time::{SystemTime, UNIX_EPOCH};

use jsonwebtoken::{Algorithm, DecodingKey, EncodingKey, Header, Validation, errors::ErrorKind};
use serde::{Deserialize, Serialize};
use thiserror::Error;

/// Must match `JWTUtil.ISSUER` in the backend.
pub const BACKEND_ISSUER: &str = "https://amigoscode.com";

/// The default secret from the backend's application.yml (dev only!).
pub const DEV_SECRET: &str = "foobar_123456789_foobar_123456789_foobar_123456789_foobar_123456789";

/// The claims we care about. Unknown claims are ignored.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Claims {
    pub sub: String,
    pub iss: String,
    pub iat: u64,
    pub exp: u64,
    /// Absent when the backend calls `issueToken(subject)` without scopes.
    #[serde(default)]
    pub scopes: Vec<String>,
}

#[derive(Debug, Error)]
pub enum AuthError {
    /// jjwt refuses HMAC keys shorter than the hash (256 bits for HS256); so do we.
    #[error("JWT secret must be at least 32 bytes for HS256, got {0}")]
    WeakSecret(usize),
    #[error("missing token")]
    Missing,
    #[error("token expired")]
    Expired,
    #[error("invalid token: {0}")]
    Invalid(#[source] jsonwebtoken::errors::Error),
}

/// Verifies backend tokens. Cheap to clone? No: wrap it in an `Arc` and share.
/// Building the key and `Validation` once (instead of per request) is the point.
pub struct JwtValidator {
    key: DecodingKey,
    validation: Validation,
}

impl JwtValidator {
    pub fn new(secret: &str) -> Result<Self, AuthError> {
        if secret.len() < 32 {
            return Err(AuthError::WeakSecret(secret.len()));
        }
        // Pin the algorithm! Accepting whatever `alg` the header claims is the
        // classic JWT vulnerability (alg=none, or RS/HS confusion).
        let mut validation = Validation::new(Algorithm::HS256);
        validation.set_issuer(&[BACKEND_ISSUER]);
        validation.set_required_spec_claims(&["exp", "sub", "iss"]);
        validation.leeway = 30; // seconds of clock skew we tolerate
        // jsonwebtoken 10+ returns a Result here (it rejects empty secrets).
        let key = DecodingKey::from_secret(secret.as_bytes()).map_err(AuthError::Invalid)?;
        Ok(Self { key, validation })
    }

    /// Validate signature, algorithm, issuer and expiry; return the claims.
    pub fn validate(&self, token: &str) -> Result<Claims, AuthError> {
        if token.is_empty() {
            return Err(AuthError::Missing);
        }
        jsonwebtoken::decode::<Claims>(token, &self.key, &self.validation)
            .map(|data| data.claims)
            .map_err(|e| match e.kind() {
                ErrorKind::ExpiredSignature => AuthError::Expired,
                _ => AuthError::Invalid(e),
            })
    }
}

impl std::fmt::Debug for JwtValidator {
    // Never print key material, not even in debug logs.
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("JwtValidator")
            .field("alg", &"HS256")
            .finish_non_exhaustive()
    }
}

/// Issue a token **exactly like the backend's `JWTUtil.issueToken`**. Used by
/// tests and the load generator (so they don't need a running backend).
pub fn issue_token(secret: &str, subject: &str, scopes: &[&str], ttl_secs: u64) -> String {
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .expect("clock after 1970")
        .as_secs();
    let claims = Claims {
        sub: subject.to_owned(),
        iss: BACKEND_ISSUER.to_owned(),
        iat: now,
        exp: now + ttl_secs,
        scopes: scopes.iter().map(|s| (*s).to_owned()).collect(),
    };
    jsonwebtoken::encode(
        &Header::new(Algorithm::HS256),
        &claims,
        &EncodingKey::from_secret(secret.as_bytes()).expect("non-empty secret"),
    )
    .expect("HS256 encoding cannot fail")
}

#[cfg(test)]
mod tests {
    use super::*;

    const FIFTEEN_DAYS: u64 = 15 * 24 * 3600;

    #[test]
    fn accepts_a_backend_style_token() {
        let token = issue_token(
            DEV_SECRET,
            "jamila@amigoscode.com",
            &["ROLE_USER"],
            FIFTEEN_DAYS,
        );
        let claims = JwtValidator::new(DEV_SECRET)
            .unwrap()
            .validate(&token)
            .unwrap();
        assert_eq!(claims.sub, "jamila@amigoscode.com");
        assert_eq!(claims.iss, BACKEND_ISSUER);
        assert_eq!(claims.scopes, ["ROLE_USER"]);
        assert_eq!(claims.exp - claims.iat, FIFTEEN_DAYS);
    }

    /// A token signed by **Java**: jjwt 0.13 (the backend's version) running
    /// `JWTUtil.issueToken`'s exact builder chain for
    /// ("jamila@amigoscode.com", "ROLE_USER") with the dev secret, `exp`
    /// pinned to 2099-01-01 so the test doesn't rot. Header is
    /// `{"alg":"HS256"}`: jjwt doesn't add `"typ":"JWT"`, and that's fine.
    const REAL_BACKEND_TOKEN: &str = include_str!("../testdata/backend-token.txt");

    #[test]
    fn accepts_a_token_signed_by_the_java_backend() {
        let claims = JwtValidator::new(DEV_SECRET)
            .unwrap()
            .validate(REAL_BACKEND_TOKEN.trim())
            .unwrap();
        assert_eq!(claims.sub, "jamila@amigoscode.com");
        assert_eq!(claims.scopes, ["ROLE_USER"]);
    }

    #[test]
    fn rejects_wrong_secret_expired_and_foreign_issuer() {
        let v = JwtValidator::new(DEV_SECRET).unwrap();

        let other_secret = issue_token(
            "another_secret_another_secret_another_secret_x",
            "a",
            &[],
            60,
        );
        assert!(matches!(
            v.validate(&other_secret),
            Err(AuthError::Invalid(_))
        ));

        // expired well beyond the 30s leeway
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_secs();
        let expired = jsonwebtoken::encode(
            &Header::new(Algorithm::HS256),
            &Claims {
                sub: "a".into(),
                iss: BACKEND_ISSUER.into(),
                iat: now - 7200,
                exp: now - 3600,
                scopes: vec![],
            },
            &EncodingKey::from_secret(DEV_SECRET.as_bytes()).unwrap(),
        )
        .unwrap();
        assert!(matches!(v.validate(&expired), Err(AuthError::Expired)));

        let foreign = jsonwebtoken::encode(
            &Header::new(Algorithm::HS256),
            &Claims {
                sub: "a".into(),
                iss: "https://evil.example".into(),
                iat: now,
                exp: now + 60,
                scopes: vec![],
            },
            &EncodingKey::from_secret(DEV_SECRET.as_bytes()).unwrap(),
        )
        .unwrap();
        assert!(matches!(v.validate(&foreign), Err(AuthError::Invalid(_))));

        assert!(matches!(v.validate(""), Err(AuthError::Missing)));
        assert!(matches!(v.validate("a.b.c"), Err(AuthError::Invalid(_))));
    }

    #[test]
    fn rejects_hs512_even_with_the_right_secret() {
        // The backend pins HS256; jjwt would pick HS512 for a 68-byte key if
        // it didn't. We must not silently accept a different algorithm.
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_secs();
        let hs512 = jsonwebtoken::encode(
            &Header::new(Algorithm::HS512),
            &Claims {
                sub: "a".into(),
                iss: BACKEND_ISSUER.into(),
                iat: now,
                exp: now + 60,
                scopes: vec![],
            },
            &EncodingKey::from_secret(DEV_SECRET.as_bytes()).unwrap(),
        )
        .unwrap();
        assert!(
            JwtValidator::new(DEV_SECRET)
                .unwrap()
                .validate(&hs512)
                .is_err()
        );
    }

    #[test]
    fn refuses_short_secrets() {
        assert!(matches!(
            JwtValidator::new("short"),
            Err(AuthError::WeakSecret(5))
        ));
    }

    #[test]
    fn debug_does_not_leak_the_key() {
        let s = format!("{:?}", JwtValidator::new(DEV_SECRET).unwrap());
        assert!(!s.contains("foobar"), "{s}");
    }
}
