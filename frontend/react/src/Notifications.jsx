import { useState } from "react";
import {
    Alert,
    Badge,
    Box,
    Button,
    Card,
    EmptyState,
    Flex,
    HStack,
    Heading,
    Icon,
    SimpleGrid,
    Spinner,
    Stack,
    Status,
    Text,
    Timeline,
    VStack,
} from "@chakra-ui/react";
import { FiInbox, FiPause, FiPlay, FiRefreshCw } from "react-icons/fi";
import SidebarWithHeader from "./components/shared/SideBar.jsx";
import { NOTIFICATION_TYPES, timeAgo, typeMeta } from "./components/notifications/notificationTypes.js";
import { POLL_INTERVAL_MS, useNotifications } from "./hooks/useNotifications.js";

const StatTile = ({ type, count }) => {
    const meta = typeMeta(type);
    return (
        <Card.Root size="sm" variant="outline" data-testid={`stat-${type}`}>
            <Card.Body>
                <HStack gap="3">
                    <Flex
                        boxSize="10"
                        rounded="full"
                        align="center"
                        justify="center"
                        bg={`${meta.colorPalette}.subtle`}
                        color={`${meta.colorPalette}.fg`}
                    >
                        <Icon as={meta.icon} boxSize="5" />
                    </Flex>
                    <Box>
                        <Text fontSize="2xl" fontWeight="bold" lineHeight="1">{count}</Text>
                        <Text fontSize="sm" color="fg.muted">{meta.label}</Text>
                    </Box>
                </HStack>
            </Card.Body>
        </Card.Root>
    );
};

const NotificationItem = ({ notification, isNew }) => {
    const { type, subject, message, recipientName, recipientEmail, customerId, sentAt } = notification;
    const meta = typeMeta(type);
    return (
        <Timeline.Item data-testid="notification-item" data-type={type}>
            <Timeline.Connector>
                <Timeline.Separator />
                <Timeline.Indicator bg={`${meta.colorPalette}.solid`} color={`${meta.colorPalette}.contrast`}>
                    <Icon as={meta.icon} />
                </Timeline.Indicator>
            </Timeline.Connector>
            <Timeline.Content pb="6">
                <HStack gap="2" wrap="wrap">
                    <Timeline.Title fontWeight="semibold">{subject}</Timeline.Title>
                    <Badge colorPalette={meta.colorPalette} variant="subtle">{meta.label}</Badge>
                    {isNew && <Badge colorPalette="purple" variant="solid">new</Badge>}
                </HStack>
                <Timeline.Description title={sentAt ? new Date(sentAt).toLocaleString() : undefined}>
                    {timeAgo(sentAt)}
                </Timeline.Description>
                {message && <Text textStyle="sm" mt="1">{message}</Text>}
                <Text textStyle="xs" color="fg.muted" mt="1">
                    to {recipientName} &lt;{recipientEmail}&gt; · customer #{customerId}
                </Text>
            </Timeline.Content>
        </Timeline.Item>
    );
};

const Notifications = ({ intervalMs = POLL_INTERVAL_MS }) => {
    const [live, setLive] = useState(true);
    const [manualRefresh, setManualRefresh] = useState(false);
    const { notifications, loading, error, lastUpdated, newIds, refresh } =
        useNotifications({ intervalMs, live });

    // only spin the button for clicks, not for every background poll
    const handleRefresh = async () => {
        setManualRefresh(true);
        await refresh();
        setManualRefresh(false);
    };

    const counts = Object.keys(NOTIFICATION_TYPES).map(type => ({
        type,
        count: notifications.filter(n => n.type === type).length,
    }));

    return (
        <SidebarWithHeader>
            <Stack gap="6" maxW="3xl" mx="auto">
                <Flex justify="space-between" align={{ base: "start", md: "center" }} gap="4"
                      direction={{ base: "column", md: "row" }}>
                    <Box>
                        <Heading as="h1" size="2xl">Activity</Heading>
                        <Text color="fg.muted">
                            Live feed from the notification-service
                        </Text>
                    </Box>
                    <HStack gap="3">
                        <Status.Root colorPalette={live ? "green" : "gray"} aria-live="polite">
                            <Status.Indicator />
                            {live ? `Live · every ${intervalMs / 1000}s` : "Paused"}
                        </Status.Root>
                        <Button
                            size="sm"
                            variant="outline"
                            onClick={() => setLive(l => !l)}
                            aria-label={live ? "Pause live updates" : "Resume live updates"}
                        >
                            {live ? <FiPause /> : <FiPlay />} {live ? "Pause" : "Resume"}
                        </Button>
                        <Button size="sm" colorPalette="blue" onClick={handleRefresh} loading={manualRefresh}>
                            <FiRefreshCw /> Refresh
                        </Button>
                    </HStack>
                </Flex>

                {lastUpdated && (
                    <Text textStyle="xs" color="fg.subtle" data-testid="last-updated">
                        Last updated {lastUpdated.toLocaleTimeString()}
                    </Text>
                )}

                {error && (
                    <Alert.Root status="error" data-testid="notifications-error">
                        <Alert.Indicator />
                        <Alert.Content>
                            <Alert.Title>Couldn't load activity</Alert.Title>
                            <Alert.Description>{error}</Alert.Description>
                        </Alert.Content>
                        <Button size="sm" variant="outline" onClick={handleRefresh}>Try again</Button>
                    </Alert.Root>
                )}

                {loading ? (
                    <VStack py="10" role="status">
                        <Spinner size="lg" color="blue.500" />
                        <Text color="fg.muted">Loading activity…</Text>
                    </VStack>
                ) : (
                    <>
                        <SimpleGrid columns={{ base: 1, sm: 3 }} gap="4">
                            {counts.map(c => <StatTile key={c.type} {...c} />)}
                        </SimpleGrid>

                        {notifications.length === 0 && !error ? (
                            <EmptyState.Root data-testid="notifications-empty">
                                <EmptyState.Content>
                                    <EmptyState.Indicator><FiInbox /></EmptyState.Indicator>
                                    <EmptyState.Title>No activity yet</EmptyState.Title>
                                    <EmptyState.Description>
                                        Register, update or delete a customer and it will show up here.
                                    </EmptyState.Description>
                                </EmptyState.Content>
                            </EmptyState.Root>
                        ) : (
                            <Timeline.Root size="lg" variant="subtle" aria-label="Activity timeline">
                                {notifications.map(n => (
                                    <NotificationItem key={n.id ?? n.eventId} notification={n} isNew={newIds.has(n.id)} />
                                ))}
                            </Timeline.Root>
                        )}
                    </>
                )}
            </Stack>
        </SidebarWithHeader>
    );
};

export default Notifications;
