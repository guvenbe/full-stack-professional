import axios from 'axios';

const API_BASE_URL = () => import.meta.env.VITE_API_BASE_URL;

export const getAuthConfig = () => ({
    headers: {
        Authorization: `Bearer ${localStorage.getItem("access_token")}`
    }
})

export const getCustomers = () =>
    axios.get(`${API_BASE_URL()}/api/v1/customers`, getAuthConfig())

export const saveCustomer = (customer) =>
    axios.post(`${API_BASE_URL()}/api/v1/customers`, customer)

export const updateCustomer = (id, update) =>
    axios.put(`${API_BASE_URL()}/api/v1/customers/${id}`, update, getAuthConfig())

export const deleteCustomer = (id) =>
    axios.delete(`${API_BASE_URL()}/api/v1/customers/${id}`, getAuthConfig())

export const login = (usernameAndPassword) =>
    axios.post(`${API_BASE_URL()}/api/v1/auth/login`, usernameAndPassword)

// Don't set Content-Type yourself: for FormData axios/the browser adds
// "multipart/form-data; boundary=..." - a hand-written header loses the boundary.
export const uploadCustomerProfilePicture = (id, formData) =>
    axios.post(
        `${API_BASE_URL()}/api/v1/customers/${id}/profile-image`,
        formData,
        getAuthConfig()
    )

export const customerProfilePictureUrl = (id) =>
    `${API_BASE_URL()}/api/v1/customers/${id}/profile-image`;
