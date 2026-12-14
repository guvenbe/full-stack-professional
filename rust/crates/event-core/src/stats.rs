//! The analytics read model: what `GET /api/stats` returns and what the
//! Dioxus dashboard renders. It lives here (not in event-analytics) so the
//! **same struct** is compiled into the server *and* into the WASM dashboard.
//! If you rename a field, both sides fail to compile together. No OpenAPI
//! generator needed.

use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::event::EventType;

/// Counts per event type. Serialized as `{"registered":1,"updated":0,...}`.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct TypeCounts {
    pub registered: u64,
    pub updated: u64,
    pub deleted: u64,
    pub unknown: u64,
}

impl TypeCounts {
    /// Build from the dense `[u64; 4]` arrays the aggregator uses internally.
    pub const fn from_array(a: [u64; 4]) -> Self {
        Self {
            registered: a[0],
            updated: a[1],
            deleted: a[2],
            unknown: a[3],
        }
    }

    pub const fn total(&self) -> u64 {
        self.registered + self.updated + self.deleted + self.unknown
    }

    pub const fn get(&self, t: EventType) -> u64 {
        match t {
            EventType::CustomerRegistered => self.registered,
            EventType::CustomerUpdated => self.updated,
            EventType::CustomerDeleted => self.deleted,
            EventType::Unknown => self.unknown,
        }
    }
}

/// Counts over one sliding window, e.g. "last 5 minutes".
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WindowCounts {
    /// Human label: "1m", "5m", "15m".
    pub label: String,
    pub seconds: u32,
    pub counts: TypeCounts,
}

/// One point of the sign-ups-per-minute series.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MinuteBucket {
    /// Start of the minute (UTC).
    pub minute: DateTime<Utc>,
    pub count: u64,
}

/// A compact view of a recent event for the "latest events" list.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EventView {
    pub event_id: Uuid,
    pub r#type: EventType,
    pub customer_id: i64,
    pub name: Option<String>,
    pub occurred_at: DateTime<Utc>,
}

/// Everything the dashboard needs, in one JSON document.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StatsSnapshot {
    pub generated_at: DateTime<Utc>,
    /// Since the analytics service started.
    pub totals: TypeCounts,
    /// Sliding windows (1m, 5m, 15m).
    pub windows: Vec<WindowCounts>,
    /// Oldest first, one entry per minute, zero-filled.
    pub signups_per_minute: Vec<MinuteBucket>,
    /// HyperLogLog estimate of distinct customer ids seen.
    pub unique_customers: u64,
    /// Average over the last few seconds.
    pub events_per_second: f64,
    /// Newest first.
    pub latest: Vec<EventView>,
}

impl StatsSnapshot {
    /// An empty snapshot (what the dashboard shows before the first message).
    pub fn empty(now: DateTime<Utc>) -> Self {
        Self {
            generated_at: now,
            totals: TypeCounts::default(),
            windows: Vec::new(),
            signups_per_minute: Vec::new(),
            unique_customers: 0,
            events_per_second: 0.0,
            latest: Vec::new(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn snapshot_json_is_camel_case_and_round_trips() {
        let mut s = StatsSnapshot::empty(DateTime::from_timestamp(1_765_620_930, 0).unwrap());
        s.totals = TypeCounts::from_array([3, 2, 1, 0]);
        s.unique_customers = 5;
        let json = serde_json::to_string(&s).unwrap();
        assert!(json.contains(r#""uniqueCustomers":5"#), "{json}");
        assert!(json.contains(r#""signupsPerMinute":[]"#), "{json}");
        let back: StatsSnapshot = serde_json::from_str(&json).unwrap();
        assert_eq!(back, s);
        assert_eq!(back.totals.total(), 6);
        assert_eq!(back.totals.get(EventType::CustomerUpdated), 2);
    }
}
