package com.amigoscode.e2e.selenium.pages;

import com.amigoscode.e2e.support.api.TestCustomer;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.Select;

/** Selenium twin of {@code playwright.pages.SignupPage}: same intent, same method names. */
public class SeleniumSignupPage extends SeleniumPage {

    public SeleniumSignupPage(WebDriver driver, String baseUrl) {
        super(driver, baseUrl);
    }

    public SeleniumSignupPage open() {
        driver.get(baseUrl + "/signup");
        return this;
    }

    public SeleniumDashboardPage register(TestCustomer customer) {
        type(inputByLabel("Name"), customer.name());
        type(inputByLabel("Email Address"), customer.email());
        type(inputByLabel("Age"), String.valueOf(customer.age()));
        type(inputByLabel("Password"), customer.password());
        new Select(inputByLabel("Gender")).selectByValue(customer.gender());
        // the button is disabled until Formik's validation passes: wait for "clickable"
        clickable(buttonWithText("Submit")).click();
        return new SeleniumDashboardPage(driver, baseUrl);
    }
}
