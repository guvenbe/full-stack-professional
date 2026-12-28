import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { http, HttpResponse } from 'msw';
import { act, renderWithProviders, screen, waitFor, within } from './test/renderWithProviders.jsx';
import { server } from './test/server.js';
import { NOTIFICATION_API, notifications } from './test/handlers.js';
import { loginAs } from './test/jwt.js';
import Notifications from './Notifications.jsx';

const URL = `${NOTIFICATION_API}/api/v1/notifications`;

const renderPage = () => renderWithProviders(<Notifications />, { route: '/notifications' });

describe('<Notifications> page', () => {
    beforeEach(() => {
        loginAs();
    });

    it('renders one timeline item per event, newest first, with type badges', async () => {
        renderPage();

        const items = await screen.findAllByTestId('notification-item');
        expect(items).toHaveLength(3);

        // sorted by sentAt desc: UPDATED (11:00), REGISTERED (10:00), DELETED (09:00)
        expect(items.map(i => i.dataset.type)).toEqual([
            'PROFILE_UPDATED', 'WELCOME', 'GOODBYE',
        ]);
        expect(within(items[1]).getByText('Welcome to Amigoscode, Jamila!')).toBeInTheDocument();
        expect(within(items[1]).getByText('Registered')).toBeInTheDocument();
        expect(within(items[1]).getByText(/jamila@amigoscode.com/)).toBeInTheDocument();

        // summary tiles count each type
        expect(within(screen.getByTestId('stat-WELCOME')).getByText('1')).toBeInTheDocument();
    });

    it('sends the JWT from localStorage', async () => {
        const token = loginAs({ sub: 'me@amigoscode.com' });
        let auth;
        server.use(http.get(URL, ({ request }) => {
            auth = request.headers.get('Authorization');
            return HttpResponse.json([]);
        }));

        renderPage();

        await waitFor(() => expect(auth).toBe(`Bearer ${token}`));
    });

    it('handles a Spring Page response ({ content: [...] })', async () => {
        server.use(http.get(URL, () => HttpResponse.json({ content: notifications.slice(0, 1), totalElements: 1 })));
        renderPage();
        expect(await screen.findAllByTestId('notification-item')).toHaveLength(1);
    });

    it('shows an empty state when there is no activity', async () => {
        server.use(http.get(URL, () => HttpResponse.json([])));
        renderPage();

        const empty = await screen.findByTestId('notifications-empty');
        expect(within(empty).getByText('No activity yet')).toBeInTheDocument();
        expect(screen.queryByTestId('notification-item')).not.toBeInTheDocument();
    });

    it('shows an error state and recovers with "Try again"', async () => {
        server.use(http.get(URL, () => HttpResponse.json({ message: 'notification-service down' }, { status: 503 })));
        const { user } = renderPage();

        const alert = await screen.findByTestId('notifications-error');
        expect(within(alert).getByText('notification-service down')).toBeInTheDocument();

        // the service comes back up
        server.resetHandlers();
        await user.click(within(alert).getByRole('button', { name: 'Try again' }));

        expect(await screen.findAllByTestId('notification-item')).toHaveLength(3);
        expect(screen.queryByTestId('notifications-error')).not.toBeInTheDocument();
    });

    it('the Refresh button fetches again', async () => {
        let calls = 0;
        server.use(http.get(URL, () => { calls++; return HttpResponse.json(notifications); }));
        const { user } = renderPage();
        await screen.findAllByTestId('notification-item');
        expect(calls).toBe(1);

        await user.click(screen.getByRole('button', { name: /refresh/i }));

        await waitFor(() => expect(calls).toBe(2));
    });

    describe('polling', () => {
        beforeEach(() => {
            // Fake ONLY the interval timers. Promises, setTimeout (used by RTL's
            // waitFor, user-event and MSW) keep running for real.
            vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        });
        afterEach(() => {
            vi.useRealTimers();
        });

        it('polls every 5 seconds and shows new events as they arrive', async () => {
            let calls = 0;
            let data = [notifications[0]];
            server.use(http.get(URL, () => { calls++; return HttpResponse.json(data); }));

            renderPage();
            expect(await screen.findAllByTestId('notification-item')).toHaveLength(1);
            expect(calls).toBe(1);

            // a new event happens on the server...
            data = [notifications[0], notifications[1]];

            // ...nothing changes until the 5s tick
            await act(() => vi.advanceTimersByTimeAsync(4999));
            expect(calls).toBe(1);

            await act(() => vi.advanceTimersByTimeAsync(1));
            await waitFor(() => expect(screen.getAllByTestId('notification-item')).toHaveLength(2));
            expect(calls).toBe(2);

            // the freshly arrived event is flagged as new
            const [newest] = screen.getAllByTestId('notification-item');
            expect(within(newest).getByText('new')).toBeInTheDocument();

            await act(() => vi.advanceTimersByTimeAsync(5000));
            await waitFor(() => expect(calls).toBe(3));
        });

        it('stops polling when paused and when unmounted', async () => {
            let calls = 0;
            server.use(http.get(URL, () => { calls++; return HttpResponse.json(notifications); }));
            const { user, unmount } = renderPage();
            await screen.findAllByTestId('notification-item');

            await user.click(screen.getByRole('button', { name: 'Pause live updates' }));
            expect(screen.getByText('Paused')).toBeInTheDocument();

            await act(() => vi.advanceTimersByTimeAsync(20_000));
            expect(calls).toBe(1);

            await user.click(screen.getByRole('button', { name: 'Resume live updates' }));
            await act(() => vi.advanceTimersByTimeAsync(5000));
            await waitFor(() => expect(calls).toBe(2));

            unmount(); // the effect cleanup must clear the interval
            await act(() => vi.advanceTimersByTimeAsync(20_000));
            expect(calls).toBe(2);
        });
    });
});
