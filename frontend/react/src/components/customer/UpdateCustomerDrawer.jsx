import { Button, CloseButton, Drawer, Portal } from "@chakra-ui/react";
import { FiX } from "react-icons/fi";
import UpdateCustomerForm from "./UpdateCustomerForm.jsx";

// Uncontrolled variant: Drawer.Root manages its own open state;
// Drawer.Trigger opens it and Drawer.ActionTrigger / CloseTrigger close it.
const UpdateCustomerDrawer = ({ fetchCustomers, initialValues, customerId }) => {
    return (
        <Drawer.Root size="xl">
            <Drawer.Trigger asChild>
                <Button
                    bg="gray.200"
                    color="black"
                    rounded="full"
                    _hover={{ transform: 'translateY(-2px)', boxShadow: 'lg' }}
                >
                    Update
                </Button>
            </Drawer.Trigger>
            <Portal>
                <Drawer.Backdrop />
                <Drawer.Positioner>
                    <Drawer.Content>
                        <Drawer.Header>
                            <Drawer.Title>Update customer</Drawer.Title>
                        </Drawer.Header>
                        <Drawer.Body>
                            <UpdateCustomerForm
                                fetchCustomers={fetchCustomers}
                                initialValues={initialValues}
                                customerId={customerId}
                            />
                        </Drawer.Body>
                        <Drawer.Footer>
                            <Drawer.ActionTrigger asChild>
                                <Button colorPalette="teal" variant="outline">
                                    <FiX /> Close
                                </Button>
                            </Drawer.ActionTrigger>
                        </Drawer.Footer>
                        <Drawer.CloseTrigger asChild>
                            <CloseButton size="sm" />
                        </Drawer.CloseTrigger>
                    </Drawer.Content>
                </Drawer.Positioner>
            </Portal>
        </Drawer.Root>
    );
};

export default UpdateCustomerDrawer;
