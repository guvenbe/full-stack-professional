package com.amigoscode.e2e.playwright.pages;

import com.amigoscode.e2e.support.api.TestCustomer;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/** Page Object for "/signup". Registering logs the user in and lands on the dashboard. */
public class SignupPage {

    private final Page page;

    public SignupPage(Page page) {
        this.page = page;
    }

    public SignupPage open() {
        page.navigate("/signup");
        return this;
    }

    public DashboardPage register(TestCustomer customer) {
        page.getByLabel("Name", new Page.GetByLabelOptions().setExact(true)).fill(customer.name());
        page.getByLabel("Email Address").fill(customer.email());
        page.getByLabel("Age").fill(String.valueOf(customer.age()));
        page.getByLabel("Password").fill(customer.password());
        page.getByLabel("Gender").selectOption(customer.gender());
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Submit")).click();
        return new DashboardPage(page);
    }
}
