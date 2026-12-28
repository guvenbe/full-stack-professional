package com.amigoscode.notification.event;

/**
 * Lifecycle events published by the backend (amigoscode-api) on topic {@code customer.events}.
 */
public enum CustomerEventType {
    CUSTOMER_REGISTERED,
    CUSTOMER_UPDATED,
    CUSTOMER_DELETED
}
