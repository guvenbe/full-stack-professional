package com.amigoscode.e2e.playwright.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/** "/dashboard/customers": one card per customer, each with Update (drawer) and Delete (alert dialog). */
public class CustomersPage {

    private final Page page;

    public CustomersPage(Page page) {
        this.page = page;
    }

    /** The card of one customer, found by its (unique) email. */
    public Locator card(String email) {
        return page.getByTestId("customer-card").filter(new Locator.FilterOptions().setHasText(email));
    }

    public Locator cardName(String email) {
        return card(email).getByRole(AriaRole.HEADING);
    }

    public CustomersPage updateName(String email, String newName) {
        card(email).getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Update")).click();
        Locator drawer = page.getByRole(AriaRole.DIALOG, new Page.GetByRoleOptions().setName("Update customer"));
        drawer.getByLabel("Name", new Locator.GetByLabelOptions().setExact(true)).fill(newName);
        drawer.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Submit")).click();
        return this;
    }

    public CustomersPage delete(String email) {
        card(email).getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Delete")).click();
        page.getByRole(AriaRole.ALERTDIALOG, new Page.GetByRoleOptions().setName("Delete Customer"))
                .getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Delete"))
                .click();
        return this;
    }

    /** Chakra toasts render with data-testid="toast"; filter by their text. */
    public Locator toast(String text) {
        return page.getByTestId("toast").filter(new Locator.FilterOptions().setHasText(text));
    }
}
