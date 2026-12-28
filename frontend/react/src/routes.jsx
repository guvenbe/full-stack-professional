// Route table lives in its own module so tests can build a MemoryRouter from it.
import Login from "./components/login/Login.jsx";
import Signup from "./components/signup/Signup.jsx";
import ProtectedRoute from "./components/shared/ProtectedRoute.jsx";
import Home from "./Home.jsx";
import Customer from "./Customer.jsx";
import Notifications from "./Notifications.jsx";
import Ask from "./Ask.jsx";

export const routes = [
    { path: "/", element: <Login /> },
    { path: "/signup", element: <Signup /> },
    { path: "/dashboard", element: <ProtectedRoute><Home /></ProtectedRoute> },
    { path: "/dashboard/customers", element: <ProtectedRoute><Customer /></ProtectedRoute> },
    { path: "/notifications", element: <ProtectedRoute><Notifications /></ProtectedRoute> },
    { path: "/ask", element: <ProtectedRoute><Ask /></ProtectedRoute> },
];
