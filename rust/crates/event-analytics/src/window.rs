//! A sliding-window counter built on a **ring buffer of time buckets**.
//!
//! Counting "events in the last 15 minutes" exactly would mean remembering
//! every event's timestamp. Instead we chop time into fixed buckets (say 1 s)
//! and keep only the last N bucket counters in a circular array:
//!
//! ```text
//!  slot = ts / width          index = slot % N
//!  ┌────┬────┬────┬────┬────┐
//!  │ 57 │ 58 │ 59 │ 55 │ 56 │   <- each cell remembers WHICH slot it holds
//!  └────┴────┴────┴────┴────┘
//!  a new event for slot 60 lands in index 0, sees "55" (stale) and resets it.
//! ```
//!
//! Memory is O(N) no matter the event rate, inserts are O(1), and the window
//! "slides" for free: stale cells are ignored when summing and recycled on the
//! next write. The price is bucket granularity: a 1-minute window with 1 s
//! buckets is accurate to the second, which is plenty for a dashboard.
//!
//! `K` is a **const generic**: the number of counters per bucket (4 event
//! types for the main window, 1 for sign-ups). `[u64; K]` lives inline in the
//! bucket, so there's no heap allocation per bucket.

/// Marks a never-used bucket. Any real slot is greater.
const EMPTY: i64 = i64::MIN;

#[derive(Debug, Clone, Copy)]
struct Bucket<const K: usize> {
    slot: i64,
    counts: [u64; K],
}

#[derive(Debug, Clone)]
pub struct SlidingWindow<const K: usize> {
    width: i64,
    buckets: Box<[Bucket<K>]>,
}

impl<const K: usize> SlidingWindow<K> {
    /// `width_secs` per bucket, `len` buckets: covers `width_secs * len` seconds.
    pub fn new(width_secs: i64, len: usize) -> Self {
        assert!(
            width_secs > 0 && len > 0,
            "window must have a positive size"
        );
        Self {
            width: width_secs,
            buckets: vec![
                Bucket {
                    slot: EMPTY,
                    counts: [0; K]
                };
                len
            ]
            .into_boxed_slice(),
        }
    }

    /// How far back this window can see, in seconds.
    pub fn capacity_secs(&self) -> i64 {
        self.width * self.buckets.len() as i64
    }

    pub fn width_secs(&self) -> i64 {
        self.width
    }

    /// Count one event at `ts_secs` (Unix seconds) in counter `k`.
    /// Returns `false` if the event is too old to fit (its cell already holds
    /// a newer slot), which only happens for events older than the capacity.
    pub fn record(&mut self, ts_secs: i64, k: usize) -> bool {
        // div_euclid/rem_euclid instead of / and %: correct for negative
        // timestamps too (-1 / 60 == 0 in Rust, but -1 div_euclid 60 == -1).
        let slot = ts_secs.div_euclid(self.width);
        let idx = slot.rem_euclid(self.buckets.len() as i64) as usize;
        let bucket = &mut self.buckets[idx];
        if bucket.slot < slot {
            // stale (or empty) cell: recycle it for the new slot
            *bucket = Bucket {
                slot,
                counts: [0; K],
            };
        } else if bucket.slot > slot {
            return false;
        }
        bucket.counts[k] += 1;
        true
    }

    /// Sum of the buckets covering the last `window_secs` up to and including
    /// `now_secs`'s bucket. Windows longer than the capacity are clamped.
    pub fn sum(&self, now_secs: i64, window_secs: i64) -> [u64; K] {
        let now_slot = now_secs.div_euclid(self.width);
        let n = (window_secs / self.width).clamp(1, self.buckets.len() as i64);
        let oldest = now_slot - n + 1;
        let mut total = [0u64; K];
        for b in self
            .buckets
            .iter()
            .filter(|b| (oldest..=now_slot).contains(&b.slot))
        {
            for (t, c) in total.iter_mut().zip(b.counts) {
                *t += c;
            }
        }
        total
    }

    /// The last `n` buckets of counter `k`, **oldest first**, zero-filled, as
    /// `(bucket_start_unix_secs, count)`. This feeds the sparkline.
    pub fn series(&self, now_secs: i64, n: usize, k: usize) -> Vec<(i64, u64)> {
        let now_slot = now_secs.div_euclid(self.width);
        let n = n.min(self.buckets.len()) as i64;
        (now_slot - n + 1..=now_slot)
            .map(|slot| {
                let b = &self.buckets[slot.rem_euclid(self.buckets.len() as i64) as usize];
                let count = if b.slot == slot { b.counts[k] } else { 0 };
                (slot * self.width, count)
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn counts_within_window_and_forgets_older_events() {
        let mut w = SlidingWindow::<2>::new(1, 60);
        w.record(1000, 0);
        w.record(1000, 0);
        w.record(1030, 1);
        w.record(1059, 0);
        assert_eq!(w.sum(1059, 60), [3, 1]);
        assert_eq!(w.sum(1059, 30), [1, 1], "only 1030..=1059");
        // one minute later the first two fall out
        assert_eq!(w.sum(1060, 60), [1, 1]);
        assert_eq!(w.sum(2000, 60), [0, 0]);
    }

    #[test]
    fn recycles_stale_cells_and_rejects_too_old_events() {
        let mut w = SlidingWindow::<1>::new(1, 10);
        assert!(w.record(5, 0));
        assert!(w.record(15, 0)); // same cell (index 5), newer slot: recycled
        assert_eq!(w.sum(15, 10), [1]);
        assert!(
            !w.record(5, 0),
            "slot 5 is older than what cell 5 now holds"
        );
    }

    #[test]
    fn minute_series_is_oldest_first_and_zero_filled() {
        let mut w = SlidingWindow::<1>::new(60, 30);
        w.record(120, 0); // minute 2
        w.record(150, 0); // minute 2
        w.record(240, 0); // minute 4
        let s = w.series(299, 4, 0);
        assert_eq!(s, vec![(60, 0), (120, 2), (180, 0), (240, 1)]);
    }

    #[test]
    fn negative_timestamps_use_euclidean_division() {
        let mut w = SlidingWindow::<1>::new(60, 5);
        w.record(-1, 0); // belongs to the minute starting at -60
        assert_eq!(w.series(-1, 1, 0), vec![(-60, 1)]);
    }
}

#[cfg(test)]
mod proptests {
    use super::*;
    use proptest::prelude::*;

    proptest! {
        /// THE property: whatever order events arrive in, the window total
        /// equals a brute-force count of events inside the window.
        #[test]
        fn sum_matches_brute_force(
            mut events in proptest::collection::vec((0i64..3_000, 0usize..3), 0..500),
            window in 1i64..=900,
            shuffle in any::<bool>(),
        ) {
            if !shuffle { events.sort_unstable(); }
            let mut w = SlidingWindow::<3>::new(1, 900);
            for &(ts, k) in &events { w.record(ts, k); }

            let now = events.iter().map(|e| e.0).max().unwrap_or(0);
            let mut expected = [0u64; 3];
            for &(ts, k) in &events {
                if ts > now - window && ts <= now { expected[k] += 1; }
            }
            prop_assert_eq!(w.sum(now, window), expected);
        }

        /// With wider buckets the same holds at bucket granularity, and the
        /// series adds up to the sum over the same span.
        #[test]
        fn series_total_equals_sum(
            events in proptest::collection::vec(0i64..10_000, 0..300),
            n in 1usize..=30,
        ) {
            let mut w = SlidingWindow::<1>::new(60, 30);
            for &ts in &events { w.record(ts, 0); }
            let now = events.iter().copied().max().unwrap_or(0);
            let series_total: u64 = w.series(now, n, 0).iter().map(|(_, c)| c).sum();
            prop_assert_eq!(series_total, w.sum(now, n as i64 * 60)[0]);
            prop_assert_eq!(w.series(now, n, 0).len(), n);
        }
    }
}
