//! Wait for Ctrl-C (SIGINT) or SIGTERM (what `docker stop` and Kubernetes send).

/// Resolves when the process is asked to stop.
pub async fn signal() {
    let ctrl_c = async {
        // If we can't even install the handler, waiting forever is the only
        // sane fallback (the process can still be killed).
        if tokio::signal::ctrl_c().await.is_err() {
            std::future::pending::<()>().await;
        }
    };

    #[cfg(unix)]
    let terminate = async {
        match tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()) {
            Ok(mut sig) => {
                sig.recv().await;
            }
            Err(_) => std::future::pending::<()>().await,
        }
    };
    #[cfg(not(unix))]
    let terminate = std::future::pending::<()>();

    tokio::select! {
        () = ctrl_c => tracing::info!("received Ctrl-C"),
        () = terminate => tracing::info!("received SIGTERM"),
    }
}
