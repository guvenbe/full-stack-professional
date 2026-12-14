import {
    Avatar,
    Box,
    Button,
    Center,
    Dialog,
    Flex,
    Heading,
    Image,
    Portal,
    Stack,
    Tag,
    Text,
} from '@chakra-ui/react';
import { useState } from 'react';
import { customerProfilePictureUrl, deleteCustomer } from "../../services/client.js";
import { errorMessage, errorNotification, successNotification } from "../../services/notification.js";
import UpdateCustomerDrawer from "./UpdateCustomerDrawer.jsx";

export default function CardWithImage({ id, name, email, age, gender, fetchCustomers }) {
    const [confirmOpen, setConfirmOpen] = useState(false);
    const [deleting, setDeleting] = useState(false);

    const handleDelete = () => {
        setDeleting(true);
        deleteCustomer(id)
            .then(() => {
                successNotification('Customer deleted', `${name} was successfully deleted`);
                fetchCustomers();
            })
            .catch(err => {
                errorNotification(err.code, errorMessage(err));
            })
            .finally(() => {
                setDeleting(false);
                setConfirmOpen(false);
            });
    };

    return (
        <Center py={6}>
            <Box
                data-testid="customer-card"
                maxW="300px"
                minW="300px"
                w="full"
                m={2}
                // v2 useColorModeValue('white','gray.800') -> v3 semantic token
                bg="bg.panel"
                boxShadow="lg"
                rounded="md"
                overflow="hidden">
                <Image
                    h="120px"
                    w="full"
                    alt=""
                    src="https://images.unsplash.com/photo-1612865547334-09cb8cb455da?ixid=MXwxMjA3fDB8MHxwaG90by1wYWdlfHx8fGVufDB8fHw%3D&ixlib=rb-1.2.1&auto=format&fit=crop&w=634&q=80"
                    objectFit="cover"
                />
                <Flex justify="center" mt={-12}>
                    {/* v2 <Avatar src name/> -> v3 Avatar.Root + Image + Fallback */}
                    <Avatar.Root size="2xl" css={{ border: '2px solid white' }}>
                        <Avatar.Fallback name={name} />
                        <Avatar.Image src={customerProfilePictureUrl(id)} alt={`${name} avatar`} />
                    </Avatar.Root>
                </Flex>

                <Box p={6}>
                    <Stack gap={2} align="center" mb={5}>
                        <Tag.Root borderRadius="full">
                            <Tag.Label>{id}</Tag.Label>
                        </Tag.Root>
                        <Heading fontSize="2xl" fontWeight={500} fontFamily="body">
                            {name}
                        </Heading>
                        <Text color="fg.muted">{email}</Text>
                        <Text color="fg.muted">Age {age} | {gender}</Text>
                    </Stack>
                </Box>
                <Stack direction="row" justify="center" gap={6} p={4}>
                    <UpdateCustomerDrawer
                        initialValues={{ name, email, age }}
                        customerId={id}
                        fetchCustomers={fetchCustomers}
                    />
                    {/* v2 AlertDialog -> v3 Dialog with role="alertdialog" */}
                    <Dialog.Root
                        role="alertdialog"
                        open={confirmOpen}
                        onOpenChange={(e) => setConfirmOpen(e.open)}
                    >
                        <Dialog.Trigger asChild>
                            <Button
                                bg="red.400"
                                color="white"
                                rounded="full"
                                _hover={{ transform: 'translateY(-2px)', boxShadow: 'lg' }}
                            >
                                Delete
                            </Button>
                        </Dialog.Trigger>
                        <Portal>
                            <Dialog.Backdrop />
                            <Dialog.Positioner>
                                <Dialog.Content>
                                    <Dialog.Header>
                                        <Dialog.Title>Delete Customer</Dialog.Title>
                                    </Dialog.Header>
                                    <Dialog.Body>
                                        Are you sure you want to delete {name}? You can't undo this action afterwards.
                                    </Dialog.Body>
                                    <Dialog.Footer>
                                        <Dialog.ActionTrigger asChild>
                                            <Button variant="outline">Cancel</Button>
                                        </Dialog.ActionTrigger>
                                        <Button colorPalette="red" loading={deleting} onClick={handleDelete}>
                                            Delete
                                        </Button>
                                    </Dialog.Footer>
                                </Dialog.Content>
                            </Dialog.Positioner>
                        </Portal>
                    </Dialog.Root>
                </Stack>
            </Box>
        </Center>
    );
}
