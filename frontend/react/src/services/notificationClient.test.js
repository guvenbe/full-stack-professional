import { describe, expect, it } from 'vitest';
import { http, HttpResponse } from 'msw';
import { server } from '../test/server.js';
import { NOTIFICATION_API, notifications } from '../test/handlers.js';
import { getNotifications, sortNewestFirst, toNotificationList } from './notificationClient.js';

describe('notificationClient', () => {
    it('calls the notification-service with the bearer token', async () => {
        localStorage.setItem('access_token', 'my-token');
        let url, auth;
        server.use(
            http.get(`${NOTIFICATION_API}/api/v1/notifications`, ({ request }) => {
                url = request.url;
                auth = request.headers.get('Authorization');
                return HttpResponse.json([]);
            })
        );

        await getNotifications();

        expect(url).toBe('http://localhost:8081/api/v1/notifications');
        expect(auth).toBe('Bearer my-token');
    });

    it('returns a plain array sorted newest first', async () => {
        const result = await getNotifications();
        expect(result.map(n => n.id)).toEqual([2, 1, 3]);
    });

    it('unwraps a Spring Data Page ({ content: [...] })', async () => {
        server.use(
            http.get(`${NOTIFICATION_API}/api/v1/notifications`, () =>
                HttpResponse.json({ content: notifications, totalElements: 3, number: 0 })
            )
        );
        const result = await getNotifications();
        expect(result).toHaveLength(3);
    });

    it('propagates server errors', async () => {
        server.use(
            http.get(`${NOTIFICATION_API}/api/v1/notifications`, () =>
                HttpResponse.json({ message: 'boom' }, { status: 500 })
            )
        );
        await expect(getNotifications()).rejects.toMatchObject({ response: { status: 500 } });
    });

    it.each([
        [[{ id: 1 }], [{ id: 1 }]],
        [{ content: [{ id: 2 }] }, [{ id: 2 }]],
        [null, []],
        [{ unexpected: true }, []],
    ])('toNotificationList(%j) -> %j', (input, expected) => {
        expect(toNotificationList(input)).toEqual(expected);
    });

    it('sortNewestFirst does not mutate its input', () => {
        const input = [{ sentAt: '2020-01-01' }, { sentAt: '2021-01-01' }];
        const sorted = sortNewestFirst(input);
        expect(sorted[0].sentAt).toBe('2021-01-01');
        expect(input[0].sentAt).toBe('2020-01-01');
    });
});
