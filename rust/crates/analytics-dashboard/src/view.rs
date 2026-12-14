//! Pure presentation helpers: no Dioxus, no browser, so they're unit-tested
//! on the host with plain `cargo test`.

use event_core::{EventType, stats::MinuteBucket};

/// CSS class suffix per event type.
pub fn type_class(t: EventType) -> &'static str {
    match t {
        EventType::CustomerRegistered => "reg",
        EventType::CustomerUpdated => "upd",
        EventType::CustomerDeleted => "del",
        EventType::Unknown => "unk",
    }
}

pub fn type_label(t: EventType) -> &'static str {
    match t {
        EventType::CustomerRegistered => "registered",
        EventType::CustomerUpdated => "updated",
        EventType::CustomerDeleted => "deleted",
        EventType::Unknown => "unknown",
    }
}

/// SVG `points` for a polyline sparkline in a `width` x `height` box.
/// Oldest bucket on the left; the max value touches the top (with a 2px pad).
pub fn sparkline_points(series: &[MinuteBucket], width: f64, height: f64) -> String {
    if series.is_empty() {
        return String::new();
    }
    let max = series.iter().map(|b| b.count).max().unwrap_or(0).max(1) as f64;
    let step = if series.len() > 1 {
        width / (series.len() - 1) as f64
    } else {
        0.0
    };
    series
        .iter()
        .enumerate()
        .map(|(i, b)| {
            let x = i as f64 * step;
            let y = height - 2.0 - (b.count as f64 / max) * (height - 4.0);
            format!("{x:.1},{y:.1}")
        })
        .collect::<Vec<_>>()
        .join(" ")
}

/// 1234567 -> "1,234,567"
pub fn thousands(n: u64) -> String {
    let s = n.to_string();
    let mut out = String::with_capacity(s.len() + s.len() / 3);
    for (i, c) in s.chars().enumerate() {
        if i > 0 && (s.len() - i) % 3 == 0 {
            out.push(',');
        }
        out.push(c);
    }
    out
}

/// Reconnect delay for the SSE stream: 0.5 s, 1 s, 2 s ... capped at 10 s.
pub fn backoff_ms(attempt: u32) -> u32 {
    500u32.saturating_mul(1 << attempt.min(5)).min(10_000)
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::DateTime;

    fn series(counts: &[u64]) -> Vec<MinuteBucket> {
        counts
            .iter()
            .enumerate()
            .map(|(i, &count)| MinuteBucket {
                minute: DateTime::from_timestamp(i as i64 * 60, 0).unwrap(),
                count,
            })
            .collect()
    }

    #[test]
    fn sparkline_scales_to_the_box() {
        assert_eq!(
            sparkline_points(&series(&[0, 5, 10]), 100.0, 40.0),
            "0.0,38.0 50.0,20.0 100.0,2.0"
        );
        assert_eq!(sparkline_points(&[], 100.0, 40.0), "");
        // all zeros: flat line at the bottom, no division by zero
        assert_eq!(
            sparkline_points(&series(&[0, 0]), 10.0, 10.0),
            "0.0,8.0 10.0,8.0"
        );
    }

    #[test]
    fn number_formatting_and_backoff() {
        assert_eq!(thousands(0), "0");
        assert_eq!(thousands(999), "999");
        assert_eq!(thousands(1_234_567), "1,234,567");
        assert_eq!(backoff_ms(0), 500);
        assert_eq!(backoff_ms(2), 2000);
        assert_eq!(backoff_ms(30), 10_000);
    }

    #[test]
    fn every_type_has_a_class() {
        assert_eq!(type_class(EventType::CustomerDeleted), "del");
        assert_eq!(type_label(EventType::Unknown), "unknown");
    }
}
