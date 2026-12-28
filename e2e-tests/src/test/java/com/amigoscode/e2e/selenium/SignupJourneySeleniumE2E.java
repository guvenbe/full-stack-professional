package com.amigoscode.e2e.selenium;

import com.amigoscode.e2e.selenium.pages.SeleniumCustomersPage;
import com.amigoscode.e2e.selenium.pages.SeleniumDashboardPage;
import com.amigoscode.e2e.selenium.pages.SeleniumLoginPage;
import com.amigoscode.e2e.selenium.pages.SeleniumSignupPage;
import com.amigoscode.e2e.support.E2ETest;
import com.amigoscode.e2e.support.FullStack;
import com.amigoscode.e2e.support.api.TestCustomer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.openqa.selenium.WebDriver;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Journey 1 again, in Selenium style, to compare with {@code CustomerJourneyPlaywrightE2E}.
 * The waiting lives in the page objects (WebDriverWait); assertions are plain AssertJ on values
 * read once, so they do NOT retry. That is the key difference from Playwright's web-first
 * assertions. Runs with local Chrome by default, or in a Selenium container with
 * {@code -De2e.selenium.container=true}.
 */
@E2ETest
@ExtendWith(SeleniumExtension.class)
@DisplayName("Sign-up journey (Selenium)")
class SignupJourneySeleniumE2E {

    @Test
    @DisplayName("1. sign up → sign out → log in → the customers page shows the new customer")
    void signUpThenFindYourselfOnTheCustomersPage(FullStack stack, WebDriver driver) {
        var customer = TestCustomer.random();

        SeleniumDashboardPage dashboard = new SeleniumSignupPage(driver, stack.frontendUrl()).open().register(customer);
        assertThat(dashboard.heading().isDisplayed()).isTrue();
        assertThat(dashboard.accountMenu().getText()).contains(customer.email());

        SeleniumLoginPage login = dashboard.signOut();
        assertThat(login.heading().isDisplayed()).isTrue();
        dashboard = login.loginAs(customer.email(), customer.password());
        assertThat(dashboard.heading().isDisplayed()).isTrue();

        SeleniumCustomersPage customers = dashboard.goToCustomers();
        assertThat(customers.card(customer.email()).isDisplayed()).isTrue();
        assertThat(customers.cardName(customer.email())).isEqualTo(customer.name());
    }
}
