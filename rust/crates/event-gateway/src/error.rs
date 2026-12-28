//! HTTP-facing errors. Each variant knows its status code; actix calls
//! `error_response()` when a handler returns `Err(ApiError)`.

use actix_web::{HttpResponse, ResponseError, http::StatusCode};
use event_core::auth::AuthError;

#[derive(Debug, thiserror::Error)]
pub enum ApiError {
    #[error("unauthorized: {0}")]
    Unauthorized(#[from] AuthError),
    #[error("server is at its connection limit, retry later")]
    Overloaded,
}

impl ResponseError for ApiError {
    fn status_code(&self) -> StatusCode {
        match self {
            ApiError::Unauthorized(_) => StatusCode::UNAUTHORIZED,
            // 503 + Retry-After is the polite way to shed load: well-behaved
            // clients back off instead of hammering us.
            ApiError::Overloaded => StatusCode::SERVICE_UNAVAILABLE,
        }
    }

    fn error_response(&self) -> HttpResponse {
        let mut resp = HttpResponse::build(self.status_code());
        match self {
            ApiError::Unauthorized(_) => resp.insert_header(("WWW-Authenticate", "Bearer")),
            ApiError::Overloaded => resp.insert_header(("Retry-After", "5")),
        };
        resp.json(serde_json::json!({ "error": self.to_string() }))
    }
}
