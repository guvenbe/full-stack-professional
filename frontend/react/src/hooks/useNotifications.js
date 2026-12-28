import { useCallback, useEffect, useRef, useState } from "react";
import { getNotifications } from "../services/notificationClient.js";
import { errorMessage } from "../services/notification.js";

export const POLL_INTERVAL_MS = 5000;

/**
 * Loads notifications once, then polls every `intervalMs` while `live` is true.
 *
 * Returns { notifications, loading, error, refreshing, lastUpdated, newIds, refresh }
 *   - loading:    true only until the very first response (success or failure)
 *   - refreshing: true while any request is in flight (drives the refresh button spinner)
 *   - newIds:     ids that arrived after the first load (for a "new" badge)
 */
export function useNotifications({ intervalMs = POLL_INTERVAL_MS, live = true } = {}) {
    const [notifications, setNotifications] = useState([]);
    const [loading, setLoading] = useState(true);
    const [refreshing, setRefreshing] = useState(false);
    const [error, setError] = useState(null);
    const [lastUpdated, setLastUpdated] = useState(null);
    const [newIds, setNewIds] = useState(() => new Set());

    const inFlight = useRef(false);
    const seenIds = useRef(null); // null = we have not loaded anything yet

    const refresh = useCallback(async () => {
        if (inFlight.current) return; // never stack requests if the server is slow
        inFlight.current = true;
        setRefreshing(true);
        try {
            const data = await getNotifications();
            if (seenIds.current !== null) {
                const fresh = data.filter(n => !seenIds.current.has(n.id)).map(n => n.id);
                if (fresh.length) setNewIds(prev => new Set([...prev, ...fresh]));
            }
            seenIds.current = new Set(data.map(n => n.id));
            setNotifications(data);
            setError(null);
            setLastUpdated(new Date());
        } catch (err) {
            setError(errorMessage(err));
        } finally {
            inFlight.current = false;
            setRefreshing(false);
            setLoading(false);
        }
    }, []);

    // initial load
    useEffect(() => {
        refresh();
    }, [refresh]);

    // polling - the cleanup function clears the interval on unmount / pause
    useEffect(() => {
        if (!live) return undefined;
        const id = setInterval(refresh, intervalMs);
        return () => clearInterval(id);
    }, [live, intervalMs, refresh]);

    return { notifications, loading, refreshing, error, lastUpdated, newIds, refresh };
}
