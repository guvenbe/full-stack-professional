package com.amigoscode.e2e.playwright.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/**
 * Page Object for "/" (login). Page objects hold the HOW (locators, clicks); tests hold the
 * WHAT (intent + assertions). Locators are user-facing: label text, role + accessible name,
 * exactly what a screen-reader user would use, so they survive CSS/markup refactors.
 */
public class LoginPage {

    private final Page page;

    public LoginPage(Page page) {
        this.page = page;
    }

    public LoginPage open() {
        page.navigate("/");
        return this;
    }

    public Locator heading() {
        return page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Sign in to your account"));
    }

    public DashboardPage loginAs(String email, String password) {
        page.getByLabel("Email", new Page.GetByLabelOptions().setExact(true)).fill(email);
        page.getByLabel("Password", new Page.GetByLabelOptions().setExact(true)).fill(password);
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Login")).click();
        return new DashboardPage(page);
    }
}
