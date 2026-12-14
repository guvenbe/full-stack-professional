/**
 * Values of notification-service's NotificationType enum - what GET /api/v1/notifications
 * returns in `type` (see contracts/notification-response.example.json). These are NOT the
 * Kafka event types (CUSTOMER_REGISTERED/...); the service translates those.
 */
export type NotificationType = 'WELCOME' | 'PROFILE_UPDATED' | 'GOODBYE';

export interface Notification {
  id: number;
  eventId: string;
  customerId: number;
  recipientEmail: string;
  recipientName: string;
  type: NotificationType;
  subject: string;
  message: string;
  sentAt: string;
}

/** Minimal shape of a Spring Data `Page<T>` response. */
export interface Page<T> {
  content: T[];
  totalElements?: number;
  number?: number;
  size?: number;
}
