// Chakra UI v3: no more <ChakraProvider theme={...}> with an implicit theme.
// You pass a "system" (tokens + recipes). `defaultSystem` is the stock one;
// use createSystem(defaultConfig, {...}) to customise it.
import { ChakraProvider, defaultSystem } from '@chakra-ui/react'
import { Toaster } from './toaster.jsx'

export const Provider = ({ children }) => (
    <ChakraProvider value={defaultSystem}>
        {children}
        <Toaster />
    </ChakraProvider>
)
