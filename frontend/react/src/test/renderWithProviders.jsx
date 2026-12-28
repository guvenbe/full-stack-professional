// Render a component the way the real app does: Chakra + Auth + Router.
import { render } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter } from 'react-router';
import { RouterProvider } from 'react-router/dom';
import { Provider } from '../components/ui/provider.jsx';
import AuthProvider from '../components/context/AuthContext.jsx';

/**
 * @param ui            element to render at `path`
 * @param options.route initial URL (default "/")
 * @param options.path  route pattern the ui is mounted at (default = route)
 * @param options.routes full route table instead of `ui` (e.g. the app's `routes`)
 * @param options.extraRoutes additional routes, e.g. a fake "/dashboard" to land on
 * @param options.userEventOptions passed to userEvent.setup (e.g. { advanceTimers })
 * @returns RTL render result + `user` (userEvent instance) + `router` (assert on router.state.location)
 */
export function renderWithProviders(
    ui,
    { route = '/', path, routes, extraRoutes = [], userEventOptions } = {}
) {
    const routeTable = routes ?? [
        { path: path ?? route, element: ui },
        ...extraRoutes,
        // anything we navigate to that isn't declared renders a marker we can assert on
        { path: '*', element: <div data-testid="not-found-route" /> },
    ];

    const router = createMemoryRouter(routeTable, { initialEntries: [route] });

    const result = render(
        <Provider>
            <AuthProvider>
                <RouterProvider router={router} />
            </AuthProvider>
        </Provider>
    );

    return { ...result, router, user: userEvent.setup(userEventOptions) };
}

export * from '@testing-library/react';
