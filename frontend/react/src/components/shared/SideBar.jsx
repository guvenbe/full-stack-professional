import {
    Avatar,
    Box,
    CloseButton,
    Drawer,
    Flex,
    HStack,
    Icon,
    IconButton,
    Image,
    Link,
    Menu,
    Portal,
    Text,
    useDisclosure,
    VStack,
} from '@chakra-ui/react';
import { NavLink, Link as RouterLink, useNavigate } from 'react-router';
import {
    FiActivity,
    FiBell,
    FiChevronDown,
    FiHome,
    FiMenu,
    FiMessageCircle,
    FiSettings,
    FiUsers
} from 'react-icons/fi';
import { useAuth } from "../context/AuthContext.jsx";

const LOGO_URL = 'https://user-images.githubusercontent.com/40702606/210880158-e7d698c2-b19a-4057-b415-09f48a746753.png';

export const LinkItems = [
    { name: 'Home', route: '/dashboard', icon: FiHome },
    { name: 'Customers', route: '/dashboard/customers', icon: FiUsers },
    { name: 'Activity', route: '/notifications', icon: FiActivity },
    { name: 'Ask', route: '/ask', icon: FiMessageCircle },
    { name: 'Settings', route: '/dashboard/settings', icon: FiSettings },
];

export default function SidebarWithHeader({ children }) {
    // useDisclosure still exists in v3, but returns `open` (not `isOpen`)
    const { open, onOpen, onClose, setOpen } = useDisclosure();
    return (
        // v2 useColorModeValue('gray.100','gray.900') -> v3 semantic token "bg.muted"
        <Box minH="100vh" bg="bg.muted">
            <SidebarContent
                onClose={onClose}
                display={{ base: 'none', md: 'block' }}
            />
            <Drawer.Root
                open={open}
                placement="start"
                onOpenChange={(e) => setOpen(e.open)}
                size="full"
            >
                <Portal>
                    <Drawer.Positioner>
                        <Drawer.Content>
                            <SidebarContent onClose={onClose} />
                        </Drawer.Content>
                    </Drawer.Positioner>
                </Portal>
            </Drawer.Root>
            <MobileNav onOpen={onOpen} />
            <Box as="main" ml={{ base: 0, md: 60 }} p="4">
                {children}
            </Box>
        </Box>
    );
}

const SidebarContent = ({ onClose, ...rest }) => {
    return (
        <Box
            as="nav"
            aria-label="Main navigation"
            transition="3s ease"
            bg="bg.panel"
            borderRightWidth="1px"
            borderRightColor="border"
            w={{ base: 'full', md: 60 }}
            pos="fixed"
            h="full"
            {...rest}>
            <Flex h="20" flexDirection="column" alignItems="center" mx="8" mb={75} mt={2} justifyContent="space-between">
                <Text fontSize="2xl" fontFamily="monospace" fontWeight="bold" mb={5}>
                    Dashboard
                </Text>
                <Image borderRadius="full" boxSize="75px" src={LOGO_URL} alt="Amigoscode" />
                <CloseButton display={{ base: 'flex', md: 'none' }} onClick={onClose} />
            </Flex>
            {LinkItems.map((link) => (
                <NavItem key={link.name} route={link.route} icon={link.icon}>
                    {link.name}
                </NavItem>
            ))}
        </Box>
    );
};

// Client-side navigation: Chakra <Link asChild> wrapping react-router's <NavLink>
// (the old code used href= which caused a full page reload on every click).
const NavItem = ({ icon, route, children, ...rest }) => {
    return (
        <Link asChild textDecoration="none" _focus={{ boxShadow: 'none' }} display="block">
            <NavLink to={route} end>
                {({ isActive }) => (
                    <Flex
                        align="center"
                        p="4"
                        mx="4"
                        borderRadius="lg"
                        className="group"
                        cursor="pointer"
                        bg={isActive ? 'blue.500' : undefined}
                        color={isActive ? 'white' : undefined}
                        _hover={{ bg: 'blue.400', color: 'white' }}
                        {...rest}>
                        {icon && (
                            <Icon mr="4" fontSize="16" _groupHover={{ color: 'white' }} as={icon} />
                        )}
                        {children}
                    </Flex>
                )}
            </NavLink>
        </Link>
    );
};

const MobileNav = ({ onOpen, ...rest }) => {
    const { logOut, customer } = useAuth();
    const navigate = useNavigate();

    return (
        <Flex
            ml={{ base: 0, md: 60 }}
            px={{ base: 4, md: 4 }}
            height="20"
            alignItems="center"
            bg="bg.panel"
            borderBottomWidth="1px"
            borderBottomColor="border"
            justifyContent={{ base: 'space-between', md: 'flex-end' }}
            {...rest}>
            {/* v2 <IconButton icon={<FiMenu/>}/> -> v3 icon goes in children */}
            <IconButton
                display={{ base: 'flex', md: 'none' }}
                onClick={onOpen}
                variant="outline"
                aria-label="open menu">
                <FiMenu />
            </IconButton>

            <Text
                display={{ base: 'flex', md: 'none' }}
                fontSize="2xl"
                fontFamily="monospace"
                fontWeight="bold">
                Logo
            </Text>

            <HStack gap={{ base: '0', md: '6' }}>
                <IconButton asChild size="lg" variant="ghost" aria-label="View activity">
                    <RouterLink to="/notifications"><FiBell /></RouterLink>
                </IconButton>
                <Flex alignItems="center">
                    {/* v2 Menu/MenuButton/MenuList/MenuItem -> v3 Menu.Root/Trigger/Content/Item */}
                    <Menu.Root>
                        <Menu.Trigger
                            py={2}
                            transition="all 0.3s"
                            _focus={{ boxShadow: 'none' }}
                            aria-label="Account menu"
                            data-testid="account-menu">
                            <HStack>
                                <Avatar.Root size="sm">
                                    <Avatar.Fallback name={customer?.username} />
                                </Avatar.Root>
                                <VStack
                                    display={{ base: 'none', md: 'flex' }}
                                    alignItems="flex-start"
                                    gap="1px"
                                    ml="2">
                                    <Text fontSize="sm">{customer?.username}</Text>
                                    {customer?.roles?.map((role) => (
                                        <Text key={role} fontSize="xs" color="fg.muted">
                                            {role}
                                        </Text>
                                    ))}
                                </VStack>
                                <Box display={{ base: 'none', md: 'flex' }}>
                                    <FiChevronDown />
                                </Box>
                            </HStack>
                        </Menu.Trigger>
                        <Portal>
                            <Menu.Positioner>
                                <Menu.Content>
                                    <Menu.Item value="profile">Profile</Menu.Item>
                                    <Menu.Item value="settings">Settings</Menu.Item>
                                    <Menu.Item value="billing">Billing</Menu.Item>
                                    <Menu.Separator />
                                    <Menu.Item
                                        value="sign-out"
                                        onSelect={() => {
                                            logOut();
                                            navigate("/");
                                        }}>
                                        Sign out
                                    </Menu.Item>
                                </Menu.Content>
                            </Menu.Positioner>
                        </Portal>
                    </Menu.Root>
                </Flex>
            </HStack>
        </Flex>
    );
};
