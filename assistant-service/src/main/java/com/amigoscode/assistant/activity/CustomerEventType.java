package com.amigoscode.assistant.activity;

/** Lifecycle events published by the backend on topic {@code customer.events}. */
public enum CustomerEventType {
    CUSTOMER_REGISTERED,
    CUSTOMER_UPDATED,
    CUSTOMER_DELETED
}
