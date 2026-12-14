//! Twelve-factor configuration with `figment`: **defaults in code, overrides
//! from environment variables**.
//!
//! Each service declares a plain struct with `Default` + serde. Figment merges
//! the providers in order (later wins):
//!
//! ```text
//! Serialized::defaults(T::default())   <- typed defaults (dev-friendly)
//!   .merge(Env::raw())                 <- KAFKA_BOOTSTRAP_SERVERS=... -> field `kafka_bootstrap_servers`
//! ```
//!
//! `Env::raw()` lower-cases variable names, so field `jwt_secret` is set by
//! `JWT_SECRET`, the very same variable the Spring services read. Unknown env
//! vars are simply ignored by serde. A badly typed one (`HTTP_PORT=abc`)
//! fails fast at startup with a message naming the key.

use figment::{
    Figment,
    providers::{Env, Serialized},
};
use serde::{Serialize, de::DeserializeOwned};

/// Load `T` from its defaults overlaid with the process environment.
///
/// `figment::Error` is large, so we box it (keeps `Result` small; clippy's
/// `result_large_err` would nag otherwise).
pub fn load<T>() -> Result<T, Box<figment::Error>>
where
    T: Default + Serialize + DeserializeOwned,
{
    figment::<T>().extract().map_err(Box::new)
}

/// The underlying `Figment`, so callers can add more providers (e.g. a TOML file).
pub fn figment<T: Default + Serialize>() -> Figment {
    Figment::from(Serialized::defaults(T::default())).merge(Env::raw())
}

#[cfg(test)]
// figment's `Jail` API fixes the closure's return type to `Result<(), figment::Error>`.
#[allow(clippy::result_large_err)]
mod tests {
    use super::*;
    use serde::Deserialize;

    #[derive(Debug, Serialize, Deserialize, PartialEq)]
    struct DemoConfig {
        kafka_bootstrap_servers: String,
        max_clients: usize,
    }

    impl Default for DemoConfig {
        fn default() -> Self {
            Self {
                kafka_bootstrap_servers: "localhost:9092".into(),
                max_clients: 10,
            }
        }
    }

    #[test]
    fn env_overrides_defaults() {
        // figment::Jail gives each closure a sandboxed environment, so tests
        // that set env vars don't race with each other.
        figment::Jail::expect_with(|jail| {
            assert_eq!(load::<DemoConfig>().unwrap(), DemoConfig::default());

            jail.set_env("KAFKA_BOOTSTRAP_SERVERS", "kafka:29092");
            jail.set_env("MAX_CLIENTS", "42");
            let cfg = load::<DemoConfig>().unwrap();
            assert_eq!(cfg.kafka_bootstrap_servers, "kafka:29092");
            assert_eq!(cfg.max_clients, 42);
            Ok(())
        });
    }

    #[test]
    fn bad_types_fail_with_the_key_name() {
        figment::Jail::expect_with(|jail| {
            jail.set_env("MAX_CLIENTS", "lots");
            let err = load::<DemoConfig>().unwrap_err();
            assert!(err.to_string().contains("MAX_CLIENTS"), "{err}");
            Ok(())
        });
    }
}
