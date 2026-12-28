//! Latency bookkeeping with HdrHistogram.
//!
//! Why not just average? Averages hide the tail. If 1% of requests take 2 s,
//! the mean barely moves but one user in a hundred is furious. HdrHistogram
//! records millions of values in a few KB with fixed relative precision
//! (3 significant digits here), so p99/p99.9 are accurate, not guessed.

use hdrhistogram::Histogram;

pub fn new_histogram() -> Histogram<u64> {
    // 1 µs .. 60 s, 3 significant figures
    Histogram::new_with_bounds(1, 60_000_000, 3).expect("valid bounds")
}

pub fn record_micros(h: &mut Histogram<u64>, micros: i64) {
    h.saturating_record(micros.clamp(1, 60_000_000) as u64);
}

/// "p50 1.23 ms  p99 4.56 ms  p99.9 7.89 ms  max 12.3 ms"
pub fn summary(h: &Histogram<u64>) -> String {
    if h.is_empty() {
        return "no samples".into();
    }
    let ms = |q: f64| h.value_at_quantile(q) as f64 / 1000.0;
    format!(
        "p50 {:.2} ms  p99 {:.2} ms  p99.9 {:.2} ms  max {:.2} ms  (n={})",
        ms(0.50),
        ms(0.99),
        ms(0.999),
        h.max() as f64 / 1000.0,
        h.len()
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn quantiles_from_a_known_distribution() {
        let mut h = new_histogram();
        for us in 1..=1000 {
            record_micros(&mut h, us * 10); // 10 µs .. 10 ms
        }
        assert_eq!(h.len(), 1000);
        let p50 = h.value_at_quantile(0.5);
        assert!((4990..=5010).contains(&p50), "p50 = {p50}");
        assert!(summary(&h).contains("p99"));
        record_micros(&mut h, -5); // clock skew can't produce negative samples
        assert_eq!(h.min(), 1);
    }
}
