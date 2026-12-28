import { describe, expect, it } from 'vitest';
import { NOTIFICATION_TYPES, timeAgo, typeMeta } from './notificationTypes.js';
import { notifications } from '../../test/handlers.js';

describe('notificationTypes', () => {
    it('maps each notification type to a label and colour', () => {
        expect(typeMeta('WELCOME')).toMatchObject({ label: 'Registered', colorPalette: 'green' });
        expect(typeMeta('PROFILE_UPDATED')).toMatchObject({ label: 'Updated', colorPalette: 'blue' });
        expect(typeMeta('GOODBYE')).toMatchObject({ label: 'Deleted', colorPalette: 'red' });
        expect(typeMeta('SOMETHING_NEW')).toMatchObject({ label: 'Event', colorPalette: 'gray' });
    });

    it('knows every type the real notification-service returns (contract guard)', () => {
        // The fixture is the shared contracts/notification-response.example.json.
        // The Kafka event names (CUSTOMER_REGISTERED, ...) are NOT valid here.
        const apiTypes = [...new Set(notifications.map(n => n.type))];
        expect(apiTypes).toHaveLength(3); // the fixture covers every NotificationType
        for (const type of apiTypes) {
            expect(NOTIFICATION_TYPES, `no label for API type ${type}`).toHaveProperty(type);
        }
        expect(typeMeta('CUSTOMER_REGISTERED')).toMatchObject({ label: 'Event' });
    });

    it('formats relative times', () => {
        const now = Date.parse('2026-12-13T12:00:00Z');
        expect(timeAgo('2026-12-13T11:55:00Z', now)).toBe('5 minutes ago');
        expect(timeAgo('2026-12-13T09:00:00Z', now)).toBe('3 hours ago');
        expect(timeAgo('2026-12-12T12:00:00Z', now)).toBe('yesterday');
        expect(timeAgo('2026-12-13T12:00:00Z', now)).toBe('now');
        expect(timeAgo('not a date', now)).toBe('');
    });
});
