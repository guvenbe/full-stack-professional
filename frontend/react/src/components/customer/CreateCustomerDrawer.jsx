// Chakra v3 Drawer is a compound component built on Ark UI / Zag state machines:
//   v2: <Drawer isOpen onClose><DrawerOverlay/><DrawerContent>...</DrawerContent></Drawer>
//   v3: <Drawer.Root open onOpenChange><Drawer.Trigger/><Portal><Drawer.Backdrop/>
//         <Drawer.Positioner><Drawer.Content>...</Drawer.Content></Drawer.Positioner></Portal></Drawer.Root>
import { useState } from "react";
import { Button, CloseButton, Drawer, Portal } from "@chakra-ui/react";
import { FiPlus, FiX } from "react-icons/fi";
import CreateCustomerForm from "../shared/CreateCustomerForm.jsx";

const CreateCustomerDrawer = ({ fetchCustomers }) => {
    const [open, setOpen] = useState(false);

    return (
        <Drawer.Root open={open} onOpenChange={(e) => setOpen(e.open)} size="xl">
            <Drawer.Trigger asChild>
                <Button colorPalette="teal">
                    <FiPlus /> Create customer
                </Button>
            </Drawer.Trigger>
            <Portal>
                <Drawer.Backdrop />
                <Drawer.Positioner>
                    <Drawer.Content>
                        <Drawer.Header>
                            <Drawer.Title>Create new customer</Drawer.Title>
                        </Drawer.Header>
                        <Drawer.Body>
                            <CreateCustomerForm
                                onSuccess={() => {
                                    fetchCustomers();
                                    setOpen(false);
                                }}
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

export default CreateCustomerDrawer;
