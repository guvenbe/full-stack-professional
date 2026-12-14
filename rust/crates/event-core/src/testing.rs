//! Small helpers for async tests across the workspace.

use std::time::Duration;

/// Poll `check` until it returns `true` or `timeout` elapses.
///
/// `F: AsyncFnMut() -> bool` is an **async closure** bound (stable since Rust
/// 1.85). Callers write `eventually(t, async || stats().total == 3)`, and
/// unlike the old `F: FnMut() -> Fut` trick, the returned future may borrow
/// from the closure's captures.
pub async fn eventually<F>(timeout: Duration, mut check: F) -> bool
where
    F: AsyncFnMut() -> bool,
{
    let deadline = tokio::time::Instant::now() + timeout;
    loop {
        if check().await {
            return true;
        }
        if tokio::time::Instant::now() >= deadline {
            return false;
        }
        tokio::time::sleep(Duration::from_millis(25)).await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn eventually_sees_state_change_and_times_out() {
        let mut calls = 0;
        assert!(
            eventually(Duration::from_secs(1), async || {
                calls += 1; // the async closure mutably borrows `calls`
                calls >= 3
            })
            .await
        );
        assert_eq!(calls, 3);

        assert!(!eventually(Duration::from_millis(60), async || false).await);
    }
}
