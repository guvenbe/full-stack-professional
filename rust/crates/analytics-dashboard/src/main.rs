//! # analytics-dashboard
//!
//! A Dioxus 0.7 single-page app compiled to WebAssembly. It subscribes to
//! event-analytics' `GET /api/stats/stream` (Server-Sent Events) and
//! re-renders whenever a new `StatsSnapshot` arrives.
//!
//! Dioxus in one paragraph: components are functions returning `Element`,
//! written with the `rsx!` macro. State lives in **signals** (`use_signal`):
//! reading a signal inside a component subscribes that component; writing it
//! re-renders exactly the subscribers. No virtual-DOM diff of the whole page
//! and no manual "setState" plumbing. Long-running async work (our SSE
//! connection) lives in a **coroutine** (`use_coroutine`) tied to the
//! component's lifetime.
//!
//! Run it: `dx serve --platform web --port 8085` (see rust/README.md).

mod view;

use dioxus::prelude::*;
use event_core::{
    EventType, StatsSnapshot,
    stats::{EventView, WindowCounts},
};

/// Analytics base URL, baked in at compile time:
/// `ANALYTICS_URL=https://analytics.example.com dx build --release`.
const API_BASE: &str = match option_env!("ANALYTICS_URL") {
    Some(url) => url,
    None => "http://localhost:8084",
};

/// `asset!` makes dx copy (and hash) the file into the bundle.
const CSS: Asset = asset!("/assets/main.css");

fn main() {
    dioxus::launch(App);
}

/// Connection state shown in the header badge.
#[derive(Debug, Clone, Copy, PartialEq)]
enum Conn {
    Connecting,
    Live,
    Reconnecting { attempt: u32 },
}

#[component]
fn App() -> Element {
    // Signals are `Copy` handles to reactive state owned by this component.
    let mut snapshot = use_signal(|| None::<StatsSnapshot>);
    let mut conn = use_signal(|| Conn::Connecting);

    // One-shot initial load over plain HTTP, so the first paint has data
    // even before the stream delivers its first frame.
    let initial = use_resource(|| async move { api::fetch_stats().await });
    use_effect(move || {
        if let Some(Ok(s)) = &*initial.read()
            && snapshot.peek().is_none()
        {
            snapshot.set(Some(s.clone()));
        }
    });

    // The live connection. The coroutine is spawned once and cancelled when
    // App unmounts; the loop reconnects with backoff when the stream dies.
    use_coroutine(move |_rx: UnboundedReceiver<()>| async move {
        let mut attempt = 0u32;
        loop {
            let url = format!("{API_BASE}/api/stats/stream");
            // `async |snap| { ... }` is an async closure (Rust 1.85+): the
            // callback can itself await, and it borrows the signals mutably.
            let ended = api::stream_stats(&url, async |snap: StatsSnapshot| {
                conn.set(Conn::Live);
                attempt = 0;
                snapshot.set(Some(snap));
            })
            .await;
            if let Err(e) = ended {
                dioxus::logger::tracing::warn!("stats stream error: {e}");
            }
            attempt += 1;
            conn.set(Conn::Reconnecting { attempt });
            gloo_timers::future::TimeoutFuture::new(view::backoff_ms(attempt)).await;
        }
    });

    rsx! {
        document::Stylesheet { href: CSS }
        main {
            header {
                h1 { "Customer events, live" }
                ConnectionBadge { conn: conn() }
            }
            match snapshot() {
                None => rsx! { p { class: "muted", "Waiting for the first snapshot from {API_BASE} ..." } },
                Some(s) => rsx! { Dashboard { snapshot: s } },
            }
        }
    }
}

#[component]
fn ConnectionBadge(conn: Conn) -> Element {
    let (class, text) = match conn {
        Conn::Connecting => ("connecting", "connecting...".to_string()),
        Conn::Live => ("live", "live".to_string()),
        Conn::Reconnecting { attempt } => ("reconnecting", format!("reconnecting (#{attempt})")),
    };
    rsx! { span { class: "badge {class}", "{text}" } }
}

/// Props must be `Clone + PartialEq`: Dioxus skips re-rendering a child
/// whose props didn't change (memoization for free).
#[component]
fn Dashboard(snapshot: StatsSnapshot) -> Element {
    let totals = snapshot.totals;
    rsx! {
        div { class: "grid",
            for t in EventType::KNOWN {
                Counter { label: view::type_label(t), class: view::type_class(t), value: totals.get(t) }
            }
            Counter { label: "unique customers (HLL)", class: "", value: snapshot.unique_customers }
            div { class: "panel counter",
                b { "{snapshot.events_per_second:.0}" }
                span { "events / second" }
            }
        }
        div { class: "grid",
            div { class: "panel",
                h2 { "Sign-ups per minute" }
                Sparkline { series: snapshot.signups_per_minute.clone() }
            }
            div { class: "panel",
                h2 { "Sliding windows" }
                WindowTable { windows: snapshot.windows.clone() }
            }
        }
        div { class: "panel",
            h2 { "Latest events" }
            LatestEvents { events: snapshot.latest.clone() }
        }
    }
}

#[component]
fn Counter(label: &'static str, class: &'static str, value: u64) -> Element {
    rsx! {
        div { class: "panel counter {class}",
            b { {view::thousands(value)} }
            span { "{label}" }
        }
    }
}

/// Inline SVG: no chart library, just a polyline.
#[component]
fn Sparkline(series: Vec<event_core::stats::MinuteBucket>) -> Element {
    const W: f64 = 300.0;
    const H: f64 = 80.0;
    // `use_memo` caches a derived value and recomputes only when its inputs
    // (here: the props it reads) change.
    let points = use_memo(use_reactive!(|series| view::sparkline_points(
        &series, W, H
    )));
    let last = series.last().map_or(0, |b| b.count);
    rsx! {
        svg { class: "spark", view_box: "0 0 {W} {H}", preserve_aspect_ratio: "none",
            polyline { points: "{points}", fill: "none", stroke: "currentColor", stroke_width: "2" }
        }
        p { class: "muted", "this minute: {last}" }
    }
}

#[component]
fn WindowTable(windows: Vec<WindowCounts>) -> Element {
    rsx! {
        table {
            thead { tr { th { "window" } th { "registered" } th { "updated" } th { "deleted" } th { "total" } } }
            tbody {
                for w in windows {
                    tr { key: "{w.label}",
                        td { "{w.label}" }
                        td { {view::thousands(w.counts.registered)} }
                        td { {view::thousands(w.counts.updated)} }
                        td { {view::thousands(w.counts.deleted)} }
                        td { {view::thousands(w.counts.total())} }
                    }
                }
            }
        }
    }
}

#[component]
fn LatestEvents(events: Vec<EventView>) -> Element {
    if events.is_empty() {
        return rsx! { p { class: "muted", "No events yet. Register a customer in the React app or run loadgen." } };
    }
    rsx! {
        ul { class: "events",
            for e in events {
                EventRow { key: "{e.event_id}", event: e }
            }
        }
    }
}

#[component]
fn EventRow(event: EventView) -> Element {
    let class = view::type_class(event.r#type);
    let label = view::type_label(event.r#type);
    let name = event.name.unwrap_or_default();
    let time = event.occurred_at.format("%H:%M:%S").to_string();
    rsx! {
        li {
            span { class: "dot {class}" }
            span { "#{event.customer_id} {name} " span { class: "muted", "{label}" } }
            span { class: "muted", "{time}" }
        }
    }
}

/// Browser I/O (fetch + EventSource) through `gloo-net`'s Rust wrappers
/// around the web-sys bindings.
mod api {
    use event_core::StatsSnapshot;
    use futures::StreamExt;
    use gloo_net::eventsource::futures::EventSource;

    pub async fn fetch_stats() -> Result<StatsSnapshot, gloo_net::Error> {
        gloo_net::http::Request::get(&format!("{}/api/stats", super::API_BASE))
            .send()
            .await?
            .json()
            .await
    }

    /// Open an EventSource and call `on_snapshot` for every frame until the
    /// stream fails. The callback is an `AsyncFnMut`: an async closure bound.
    pub async fn stream_stats<F>(url: &str, mut on_snapshot: F) -> Result<(), String>
    where
        F: AsyncFnMut(StatsSnapshot),
    {
        let mut source = EventSource::new(url).map_err(|e| format!("{e:?}"))?;
        // Unnamed SSE events arrive with type "message".
        let mut messages = source.subscribe("message").map_err(|e| format!("{e:?}"))?;
        while let Some(item) = messages.next().await {
            let (_, msg) = item.map_err(|e| format!("{e:?}"))?;
            let Some(text) = msg.data().as_string() else {
                continue;
            };
            match serde_json::from_str::<StatsSnapshot>(&text) {
                Ok(snap) => on_snapshot(snap).await,
                Err(e) => dioxus::logger::tracing::warn!("bad snapshot JSON: {e}"),
            }
        }
        source.close();
        Ok(())
    }
}
