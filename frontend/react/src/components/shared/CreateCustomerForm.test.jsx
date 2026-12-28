import { describe, expect, it, vi } from 'vitest';
import { http, HttpResponse } from 'msw';
import { renderWithProviders, screen, waitFor } from '../../test/renderWithProviders.jsx';
import { server } from '../../test/server.js';
import { API } from '../../test/handlers.js';
import CreateCustomerForm, { createCustomerSchema } from './CreateCustomerForm.jsx';

const valid = { name: 'Jane', email: 'jane@amigoscode.com', age: 25, password: 'secret', gender: 'FEMALE' };

// Part 1: the Yup schema is plain JS - test it directly, no rendering needed.
describe('createCustomerSchema (Yup)', () => {
    it('accepts a valid customer', async () => {
        await expect(createCustomerSchema.validate(valid)).resolves.toEqual(valid);
    });

    it.each([
        ['name', '', 'Required'],
        ['name', 'A very very long name', 'Must be 15 characters or less'],
        ['email', 'nope', 'Invalid email address'],
        ['age', 15, 'Must be at least 16 years of age'],
        ['age', 101, 'Must be less than 100 years of age'],
        ['password', 'abc', 'Must be 4 characters or more'],
        ['gender', 'OTHER', 'Invalid gender'],
    ])('rejects %s=%j with "%s"', async (field, value, message) => {
        await expect(
            createCustomerSchema.validateAt(field, { ...valid, [field]: value })
        ).rejects.toThrow(message);
    });
});

// Part 2: the form wiring - labels, error messages, submit.
describe('<CreateCustomerForm>', () => {
    const fillForm = async (user, values = valid) => {
        await user.type(screen.getByLabelText('Name'), values.name);
        await user.type(screen.getByLabelText('Email Address'), values.email);
        const age = screen.getByLabelText('Age');
        await user.clear(age);
        await user.type(age, String(values.age));
        await user.type(screen.getByLabelText('Password'), values.password);
        await user.selectOptions(screen.getByLabelText('Gender'), values.gender);
    };

    it('shows "Required" errors when submitting an empty form', async () => {
        const { user } = renderWithProviders(<CreateCustomerForm onSuccess={vi.fn()} />);

        await user.click(screen.getByRole('button', { name: 'Submit' }));

        // name, email, password, gender are all required; age=0 fails "min 16"
        expect(await screen.findAllByText('Required')).toHaveLength(4);
        expect(screen.getByText('Must be at least 16 years of age')).toBeInTheDocument();
    });

    it('saves the customer and hands the JWT to onSuccess', async () => {
        let posted;
        server.use(
            http.post(`${API}/api/v1/customers`, async ({ request }) => {
                posted = await request.json();
                return new HttpResponse(null, { status: 201, headers: { Authorization: 'jwt-from-server' } });
            })
        );
        const onSuccess = vi.fn();
        const { user } = renderWithProviders(<CreateCustomerForm onSuccess={onSuccess} />);

        await fillForm(user);
        await user.click(screen.getByRole('button', { name: 'Submit' }));

        await waitFor(() => expect(onSuccess).toHaveBeenCalledWith('jwt-from-server'));
        expect(posted).toEqual(valid);
        expect(await screen.findByText('Jane was successfully saved')).toBeInTheDocument();
    });

    it('shows the server error message and does not call onSuccess', async () => {
        server.use(
            http.post(`${API}/api/v1/customers`, () =>
                HttpResponse.json({ message: 'email already taken' }, { status: 409 })
            )
        );
        const onSuccess = vi.fn();
        const { user } = renderWithProviders(<CreateCustomerForm onSuccess={onSuccess} />);

        await fillForm(user);
        await user.click(screen.getByRole('button', { name: 'Submit' }));

        expect(await screen.findByText('email already taken')).toBeInTheDocument();
        expect(onSuccess).not.toHaveBeenCalled();
    });
});
