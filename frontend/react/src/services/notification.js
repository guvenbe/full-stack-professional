// Toast helpers used across the app (unchanged public API: successNotification / errorNotification).
// Chakra v3: `status` -> `type`, `isClosable` -> `closable`.
import { toaster } from '../components/ui/toaster.jsx'

const notification = (title, description, type) => {
    toaster.create({
        title,
        description,
        type,
        closable: true,
        duration: 4000,
    })
}

export const successNotification = (title, description) =>
    notification(title, description, 'success')

export const errorNotification = (title, description) =>
    notification(title, description, 'error')

/** Pull a human readable message out of an axios error (network errors have no response!). */
export const errorMessage = (err) =>
    err?.response?.data?.message ?? err?.message ?? 'Something went wrong'
