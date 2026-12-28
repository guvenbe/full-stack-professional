package com.amigoscode.e2e.playwright.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/** The logged-in shell: heading, account menu and the sidebar navigation. */
public class DashboardPage {

    private final Page page;

    public DashboardPage(Page page) {
        this.page = page;
    }

    public Locator heading() {
        return page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Dashboard").setLevel(1));
    }

    public Locator accountMenu() {
        return page.getByTestId("account-menu");
    }

    public LoginPage signOut() {
        accountMenu().click();
        page.getByRole(AriaRole.MENUITEM, new Page.GetByRoleOptions().setName("Sign out")).click();
        return new LoginPage(page);
    }

    public CustomersPage goToCustomers() {
        navLink("Customers").click();
        return new CustomersPage(page);
    }

    public ActivityPage goToActivity() {
        navLink("Activity").click();
        return new ActivityPage(page);
    }

    private Locator navLink(String name) {
        // role locators ignore hidden elements, so the (closed) mobile drawer's copy is skipped
        return page.getByRole(AriaRole.NAVIGATION, new Page.GetByRoleOptions().setName("Main navigation"))
                .getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName(name));
    }
}
