import { FiEdit3, FiHelpCircle, FiUserPlus, FiUserX } from "react-icons/fi";

// One place that decides how each notification type looks.
// Keys are the values of notification-service's NotificationType enum, i.e. what
// GET /api/v1/notifications returns in `type` (see contracts/notification-response.example.json).
// NOT the Kafka event types (CUSTOMER_REGISTERED/...): the service translates those.
export const NOTIFICATION_TYPES = {
    WELCOME:         { label: "Registered", icon: FiUserPlus, colorPalette: "green" },
    PROFILE_UPDATED: { label: "Updated",    icon: FiEdit3,    colorPalette: "blue" },
    GOODBYE:         { label: "Deleted",    icon: FiUserX,    colorPalette: "red" },
};

const UNKNOWN_TYPE = { label: "Event", icon: FiHelpCircle, colorPalette: "gray" };

export const typeMeta = (type) => NOTIFICATION_TYPES[type] ?? UNKNOWN_TYPE;

const rtf = new Intl.RelativeTimeFormat("en", { numeric: "auto" });
const UNITS = [
    ["year", 60 * 60 * 24 * 365],
    ["month", 60 * 60 * 24 * 30],
    ["week", 60 * 60 * 24 * 7],
    ["day", 60 * 60 * 24],
    ["hour", 60 * 60],
    ["minute", 60],
    ["second", 1],
];

/** "5 minutes ago", "now", "yesterday"... */
export const timeAgo = (isoDate, now = Date.now()) => {
    const time = Date.parse(isoDate);
    if (Number.isNaN(time)) return "";
    const diffSeconds = Math.round((time - now) / 1000);
    for (const [unit, seconds] of UNITS) {
        if (Math.abs(diffSeconds) >= seconds || unit === "second") {
            return rtf.format(Math.round(diffSeconds / seconds), unit);
        }
    }
    return "";
};
