import { Navigate } from "react-router";
import { useAuth } from "../context/AuthContext.jsx";

// Before: useEffect + navigate("/") and render "" meanwhile.
// After: declarative <Navigate>, which redirects during render (no flash, no effect).
const ProtectedRoute = ({ children }) => {
    const { isCustomerAuthenticated } = useAuth();

    if (!isCustomerAuthenticated()) {
        return <Navigate to="/" replace />;
    }
    return children;
};

export default ProtectedRoute;
