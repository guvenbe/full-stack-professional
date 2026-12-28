import { describe, expect, it } from 'vitest';
import { renderWithProviders, screen } from '../../test/renderWithProviders.jsx';
import { loginAs, makeJwt } from '../../test/jwt.js';
import ProtectedRoute from './ProtectedRoute.jsx';

const renderProtected = () =>
    renderWithProviders(
        <ProtectedRoute><h1>Secret dashboard</h1></ProtectedRoute>,
        {
            route: '/dashboard',
            extraRoutes: [{ path: '/', element: <h1>Login page</h1> }],
        }
    );

describe('<ProtectedRoute>', () => {
    it('redirects anonymous users to the login page', async () => {
        const { router } = renderProtected();

        expect(await screen.findByRole('heading', { name: 'Login page' })).toBeInTheDocument();
        expect(screen.queryByText('Secret dashboard')).not.toBeInTheDocument();
        expect(router.state.location.pathname).toBe('/');
    });

    it('redirects when the token is expired', async () => {
        localStorage.setItem('access_token', makeJwt({ expiresInSeconds: -1 }));
        renderProtected();
        expect(await screen.findByRole('heading', { name: 'Login page' })).toBeInTheDocument();
    });

    it('renders the children for an authenticated user', async () => {
        loginAs();
        const { router } = renderProtected();

        expect(await screen.findByRole('heading', { name: 'Secret dashboard' })).toBeInTheDocument();
        expect(router.state.location.pathname).toBe('/dashboard');
    });
});
