// Chakra UI v3 replaced `useToast` / `createStandaloneToast` with a
// "toaster" store you create once and render once (see main.jsx).
// You can call `toaster.create(...)` from anywhere - even outside React.
import {
    Toaster as ChakraToaster,
    Portal,
    Spinner,
    Stack,
    Toast,
    createToaster,
} from '@chakra-ui/react'

export const toaster = createToaster({
    placement: 'bottom-end',
    pauseOnPageIdle: true,
})

export const Toaster = () => (
    <Portal>
        <ChakraToaster toaster={toaster} insetInline={{ mdDown: '4' }}>
            {(toast) => (
                <Toast.Root width={{ md: 'sm' }} data-testid="toast">
                    {toast.type === 'loading' ? (
                        <Spinner size="sm" color="blue.solid" />
                    ) : (
                        <Toast.Indicator />
                    )}
                    <Stack gap="1" flex="1" maxWidth="100%">
                        {toast.title && <Toast.Title>{toast.title}</Toast.Title>}
                        {toast.description && (
                            <Toast.Description>{toast.description}</Toast.Description>
                        )}
                    </Stack>
                    {toast.closable && <Toast.CloseTrigger />}
                </Toast.Root>
            )}
        </ChakraToaster>
    </Portal>
)
