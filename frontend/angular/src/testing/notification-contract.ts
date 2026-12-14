// Test-only. The notification-service response every spec mocks with comes from ONE
// shared fixture at the repo root, also used by the React tests, so both frontends
// test against the same shape. It mirrors notification-service's NotificationResponse
// record + NotificationType enum (WELCOME / PROFILE_UPDATED / GOODBYE).
// Next step: replace this hand-written fixture with a consumer-driven contract
// (Pact, or Spring Cloud Contract stubs) verified against the real service in CI.
import contract from '../../../../contracts/notification-response.example.json';
import { Notification } from '../app/models/notification';

/** GET /api/v1/notifications as the real service returns it. */
export const contractNotifications: Notification[] = contract as Notification[];
