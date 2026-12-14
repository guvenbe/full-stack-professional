import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
// react-router v8: RouterProvider comes from "react-router/dom" (it wires up react-dom's flushSync),
// everything else from "react-router". The react-router-dom package no longer exists.
import { createBrowserRouter } from "react-router";
import { RouterProvider } from "react-router/dom";
import { Provider } from "./components/ui/provider.jsx";
import AuthProvider from "./components/context/AuthContext.jsx";
import { routes } from "./routes.jsx";
import './index.css'

const router = createBrowserRouter(routes);

createRoot(document.getElementById('root')).render(
    <StrictMode>
        <Provider>
            <AuthProvider>
                <RouterProvider router={router} />
            </AuthProvider>
        </Provider>
    </StrictMode>,
)
