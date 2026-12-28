package com.amigoscode.e2e.support.api;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Test data with a unique email per test: E2E tests share one database for the whole run,
 * so they must never depend on (or collide with) each other's data.
 */
public record TestCustomer(String name, String email, String password, int age, String gender) {

    public static TestCustomer random() {
        String suffix = Long.toString(System.nanoTime(), 36) + ThreadLocalRandom.current().nextInt(1000);
        // the UI validates name <= 15 chars
        String name = ("E2E " + suffix).substring(0, Math.min(15, 4 + suffix.length()));
        return new TestCustomer(name, "e2e." + suffix + "@amigoscode.com", "password", 30, "MALE");
    }

    public TestCustomer withName(String newName) {
        return new TestCustomer(newName, email, password, age, gender);
    }
}
