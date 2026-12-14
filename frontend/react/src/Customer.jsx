import { Spinner, Text, Wrap, WrapItem } from '@chakra-ui/react';
import SidebarWithHeader from "./components/shared/SideBar.jsx";
import { useCallback, useEffect, useState } from 'react';
import { getCustomers } from "./services/client.js";
import CardWithImage from "./components/customer/CustomerCard.jsx";
import CreateCustomerDrawer from "./components/customer/CreateCustomerDrawer.jsx";
import { errorMessage, errorNotification } from "./services/notification.js";

const Customer = () => {
    const [customers, setCustomers] = useState([]);
    const [loading, setLoading] = useState(false);
    const [err, setError] = useState("");

    const fetchCustomers = useCallback(() => {
        setLoading(true);
        setError("");
        getCustomers().then(res => {
            setCustomers(res.data);
        }).catch(err => {
            setError(errorMessage(err));
            errorNotification(err.code, errorMessage(err));
        }).finally(() => {
            setLoading(false);
        });
    }, []);

    useEffect(() => {
        fetchCustomers();
    }, [fetchCustomers]);

    if (loading) {
        return (
            <SidebarWithHeader>
                {/* v2 thickness/emptyColor props are gone; use borderWidth + colorPalette */}
                <Spinner borderWidth="4px" animationDuration="0.65s" color="blue.500" size="xl" />
            </SidebarWithHeader>
        );
    }

    if (err) {
        return (
            <SidebarWithHeader>
                <CreateCustomerDrawer fetchCustomers={fetchCustomers} />
                <Text mt={5}>Ooops there was an error</Text>
            </SidebarWithHeader>
        );
    }

    if (customers.length <= 0) {
        return (
            <SidebarWithHeader>
                <CreateCustomerDrawer fetchCustomers={fetchCustomers} />
                <Text mt={5}>No customers available</Text>
            </SidebarWithHeader>
        );
    }

    return (
        <SidebarWithHeader>
            <CreateCustomerDrawer fetchCustomers={fetchCustomers} />
            <Wrap justify="center" gap="30px">
                {customers.map((customer) => (
                    <WrapItem key={customer.id}>
                        <CardWithImage {...customer} fetchCustomers={fetchCustomers} />
                    </WrapItem>
                ))}
            </Wrap>
        </SidebarWithHeader>
    );
};

export default Customer;
