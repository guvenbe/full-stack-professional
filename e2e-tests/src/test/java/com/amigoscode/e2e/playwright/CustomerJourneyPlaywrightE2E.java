package com.amigoscode.e2e.playwright;

import com.amigoscode.e2e.playwright.pages.ActivityPage;
import com.amigoscode.e2e.playwright.pages.CustomersPage;
import com.amigoscode.e2e.playwright.pages.DashboardPage;
import com.amigoscode.e2e.playwright.pages.LoginPage;
import com.amigoscode.e2e.playwright.pages.SignupPage;
import com.amigoscode.e2e.support.E2EConfig;
import com.amigoscode.e2e.support.E2ETest;
import com.amigoscode.e2e.support.FullStack;
import com.amigoscode.e2e.support.api.ApiClient;
import com.amigoscode.e2e.support.api.TestCustomer;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.assertions.LocatorAssertions;
import com.microsoft.playwright.assertions.PlaywrightAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.extension.ExtendWith;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/**
 * The user journeys through the real React UI, real APIs, real Postgres and Kafka.
 * Note there is not a single sleep: every {@code assertThat(locator)} RETRIES until the
 * condition holds or the timeout expires (web-first assertions), and every action
 * ({@code click}, {@code fill}) first waits until the element is visible, enabled and stable.
 */
@E2ETest
@ExtendWith(PlaywrightExtension.class)
@DisabledIfSystemProperty(named = E2EConfig.SELENIUM_CONTAINER, matches = "true")
@DisplayName("Customer journeys (Playwright)")
class CustomerJourneyPlaywrightE2E {

    private ApiClient api;

    @BeforeAll
    static void assertionTimeout() {
        // default is 5 s; a cold full stack (first JIT, first Kafka fetch) deserves a bit more
        PlaywrightAssertions.setDefaultAssertionTimeout(10_000);
    }

    @BeforeEach
    void setUp(FullStack stack) {
        api = new ApiClient(stack.backendUrl(), stack.notificationUrl());
    }

    @Test
    @DisplayName("1. sign up → sign out → log in → the customers page shows the new customer")
    void signUpThenFindYourselfOnTheCustomersPage(Page page) {
        var customer = TestCustomer.random();

        DashboardPage dashboard = new SignupPage(page).open().register(customer);
        assertThat(dashboard.heading()).isVisible();
        assertThat(dashboard.accountMenu()).containsText(customer.email());

        // explicit sign out + log in: proves the stored credentials and the real JWT work
        LoginPage login = dashboard.signOut();
        assertThat(login.heading()).isVisible();
        dashboard = login.loginAs(customer.email(), customer.password());
        assertThat(dashboard.heading()).isVisible();

        CustomersPage customers = dashboard.goToCustomers();
        assertThat(customers.card(customer.email())).isVisible();
        assertThat(customers.cardName(customer.email())).hasText(customer.name());
    }

    @Test
    @DisplayName("2. update a customer's name and see the card change")
    void updateCustomer(Page page) {
        // Arrange through the API (fast, not what we test here), act + assert through the UI
        var customer = TestCustomer.random();
        api.register(customer);
        String newName = "Upd " + customer.name().substring(4, Math.min(customer.name().length(), 14));

        CustomersPage customers = new LoginPage(page).open()
                .loginAs(customer.email(), customer.password())
                .goToCustomers();
        assertThat(customers.cardName(customer.email())).hasText(customer.name());

        customers.updateName(customer.email(), newName);

        assertThat(customers.toast("Customer updated")).isVisible();
        assertThat(customers.cardName(customer.email())).hasText(newName);
    }

    @Test
    @DisplayName("3. the Activity page shows the registration event that travelled through Kafka")
    void activityShowsRegistrationEvent(Page page) {
        var customer = TestCustomer.random();
        DashboardPage dashboard = new SignupPage(page).open().register(customer);
        assertThat(dashboard.heading()).isVisible();

        ActivityPage activity = dashboard.goToActivity();
        assertThat(activity.heading()).isVisible();

        // Eventually consistent: backend commit → outbox relay (500 ms) → Kafka → consumer → DB,
        // and the page polls every 5 s. Don't sleep: give the assertion a generous timeout and let
        // it retry. It passes the moment the item shows up, usually within a second or two.
        var registration = activity.notificationsFor(customer.email());
        assertThat(registration).isVisible(new LocatorAssertions.IsVisibleOptions().setTimeout(30_000));
        assertThat(registration).containsText("Welcome to Amigoscode");
    }

    /**
     * Regression test for the contract bug this suite found on its first run: the notification-service
     * API returns {@code "type": "WELCOME"} (its NotificationType), but both frontends keyed on the
     * Kafka event type {@code CUSTOMER_REGISTERED}, so the item rendered as a generic "Event" and the
     * "Registered" counter stayed 0. Every unit test was green on both sides because each side mocked
     * the other with its OWN idea of the contract. Fixed by making the frontends use the API's values
     * (and a shared fixture, contracts/notification-response.example.json, for their unit tests).
     */
    @Test
    @DisplayName("3b. the registration notification (type WELCOME) is labelled \"Registered\"")
    void activityLabelsRegistrationEvent(Page page) {
        var customer = TestCustomer.random();
        api.register(customer);

        ActivityPage activity = new LoginPage(page).open()
                .loginAs(customer.email(), customer.password())
                .goToActivity();

        var registered = activity.notificationFor(customer.email(), "WELCOME");
        assertThat(registered).isVisible(new LocatorAssertions.IsVisibleOptions().setTimeout(30_000));
        assertThat(registered.getByText("Registered", new com.microsoft.playwright.Locator.GetByTextOptions().setExact(true)))
                .isVisible();
    }

    @Test
    @DisplayName("4. delete another customer through the confirmation dialog")
    void deleteCustomer(Page page) {
        var actor = TestCustomer.random();
        var victim = TestCustomer.random();
        api.register(actor);
        api.register(victim);

        CustomersPage customers = new LoginPage(page).open()
                .loginAs(actor.email(), actor.password())
                .goToCustomers();
        assertThat(customers.card(victim.email())).isVisible();

        customers.delete(victim.email());

        assertThat(customers.toast("Customer deleted")).isVisible();
        assertThat(customers.card(victim.email())).hasCount(0);
        assertThat(customers.card(actor.email())).isVisible();
    }
}
