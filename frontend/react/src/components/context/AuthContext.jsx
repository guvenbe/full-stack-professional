import { createContext, useContext, useState } from "react";
import { login as performLogin } from "../../services/client.js";
// jwt-decode v4: the default export is gone - use the named export.
import { jwtDecode } from "jwt-decode";

const AuthContext = createContext({});

const TOKEN_KEY = "access_token";

const customerFromToken = (token) => {
    if (!token) return null;
    try {
        const decoded = jwtDecode(token);
        return { username: decoded.sub, roles: decoded.scopes ?? [] };
    } catch {
        // a garbage token in localStorage should not crash the app
        return null;
    }
};

const AuthProvider = ({ children }) => {

    // Lazy initial state: read the token once on first render (no effect + extra render).
    const [customer, setCustomer] = useState(
        () => customerFromToken(localStorage.getItem(TOKEN_KEY))
    );

    const setCustomerFromToken = () => {
        setCustomer(customerFromToken(localStorage.getItem(TOKEN_KEY)));
    };

    const login = async (usernameAndPassword) => {
        const res = await performLogin(usernameAndPassword);
        const jwtToken = res.headers["authorization"];
        localStorage.setItem(TOKEN_KEY, jwtToken);
        setCustomer(customerFromToken(jwtToken));
        return res;
    };

    const logOut = () => {
        localStorage.removeItem(TOKEN_KEY);
        setCustomer(null);
    };

    const isCustomerAuthenticated = () => {
        const token = localStorage.getItem(TOKEN_KEY);
        if (!token) {
            return false;
        }
        try {
            const { exp: expiration } = jwtDecode(token);
            if (expiration && Date.now() > expiration * 1000) {
                logOut();
                return false;
            }
            return true;
        } catch {
            logOut();
            return false;
        }
    };

    // React 19: <Context> can be rendered directly as a provider.
    return (
        <AuthContext value={{
            customer,
            login,
            logOut,
            isCustomerAuthenticated,
            setCustomerFromToken
        }}>
            {children}
        </AuthContext>
    );
};

export const useAuth = () => useContext(AuthContext);

export default AuthProvider;
