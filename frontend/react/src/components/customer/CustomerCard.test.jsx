import { describe, expect, it, vi } from 'vitest';
import { http, HttpResponse } from 'msw';
import { renderWithProviders, screen, waitFor, within } from '../../test/renderWithProviders.jsx';
import { server } from '../../test/server.js';
import { API } from '../../test/handlers.js';
import CustomerCard from './CustomerCard.jsx';

const jamila = { id: 1, name: 'Jamila', email: 'jamila@amigoscode.com', age: 22, gender: 'FEMALE' };

const renderCard = (props = {}) => {
    const fetchCustomers = vi.fn();
    const utils = renderWithProviders(<CustomerCard {...jamila} fetchCustomers={fetchCustomers} {...props} />);
    return { ...utils, fetchCustomers };
};

describe('<CustomerCard>', () => {
    it('renders the customer details', () => {
        renderCard();
        const card = screen.getByTestId('customer-card');
        expect(within(card).getByRole('heading', { name: 'Jamila' })).toBeInTheDocument();
        expect(within(card).getByText('jamila@amigoscode.com')).toBeInTheDocument();
        expect(within(card).getByText('Age 22 | FEMALE')).toBeInTheDocument();
        expect(within(card).getByText('1')).toBeInTheDocument();
    });

    it('asks for confirmation and can be cancelled', async () => {
        const { user, fetchCustomers } = renderCard();

        await user.click(screen.getByRole('button', { name: 'Delete' }));

        const dialog = await screen.findByRole('alertdialog');
        expect(within(dialog).getByText(/are you sure you want to delete jamila/i)).toBeInTheDocument();

        await user.click(within(dialog).getByRole('button', { name: 'Cancel' }));

        await waitFor(() => expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument());
        expect(fetchCustomers).not.toHaveBeenCalled();
    });

    it('deletes the customer after confirming, then refreshes the list', async () => {
        let deletedId;
        server.use(
            http.delete(`${API}/api/v1/customers/:id`, ({ params }) => {
                deletedId = params.id;
                return new HttpResponse(null, { status: 204 });
            })
        );
        const { user, fetchCustomers } = renderCard();

        await user.click(screen.getByRole('button', { name: 'Delete' }));
        const dialog = await screen.findByRole('alertdialog');
        await user.click(within(dialog).getByRole('button', { name: 'Delete' }));

        await waitFor(() => expect(fetchCustomers).toHaveBeenCalledTimes(1));
        expect(deletedId).toBe('1');
        expect(await screen.findByText('Jamila was successfully deleted')).toBeInTheDocument();
        await waitFor(() => expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument());
    });

    it('shows an error toast when the delete fails', async () => {
        server.use(
            http.delete(`${API}/api/v1/customers/:id`, () =>
                HttpResponse.json({ message: 'customer with id [1] not found' }, { status: 404 })
            )
        );
        const { user, fetchCustomers } = renderCard();

        await user.click(screen.getByRole('button', { name: 'Delete' }));
        const dialog = await screen.findByRole('alertdialog');
        await user.click(within(dialog).getByRole('button', { name: 'Delete' }));

        expect(await screen.findByText('customer with id [1] not found')).toBeInTheDocument();
        expect(fetchCustomers).not.toHaveBeenCalled();
    });

    it('opens the update drawer with the current values', async () => {
        const { user } = renderCard();
        await user.click(screen.getByRole('button', { name: 'Update' }));

        const drawer = await screen.findByRole('dialog');
        expect(within(drawer).getByText('Update customer')).toBeInTheDocument();
        expect(within(drawer).getByLabelText('Name')).toHaveValue('Jamila');
        expect(within(drawer).getByLabelText('Age')).toHaveValue(22);
    });
});
