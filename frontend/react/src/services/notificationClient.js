// Talks to the notification-service (a separate Spring Boot app, default :8081)
// which records an event every time a customer is registered / updated / deleted.
import axios from 'axios';
import { getAuthConfig } from './client.js';

const NOTIFICATION_API_BASE_URL = () => import.meta.env.VITE_NOTIFICATION_API_BASE_URL;

/**
 * The endpoint may return either a plain JSON array or a Spring Data `Page`
 * ({ content: [...], totalElements, ... }). Normalise both to an array.
 */
export const toNotificationList = (data) => {
    if (Array.isArray(data)) return data;
    if (data && Array.isArray(data.content)) return data.content;
    return [];
};

/** Newest first. Items without a date sink to the bottom. */
export const sortNewestFirst = (notifications) =>
    [...notifications].sort(
        (a, b) => (Date.parse(b.sentAt) || 0) - (Date.parse(a.sentAt) || 0)
    );

export const getNotifications = async () => {
    const res = await axios.get(
        `${NOTIFICATION_API_BASE_URL()}/api/v1/notifications`,
        getAuthConfig()
    );
    return sortNewestFirst(toNotificationList(res.data));
};
