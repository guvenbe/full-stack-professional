package com.amigoscode.e2e.playwright.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/**
 * "/notifications" (Activity): a timeline fed by the notification-service, polled every 5 s.
 * Items carry {@code data-testid="notification-item"} and {@code data-type="<notification type>"} (notification-service's NotificationType: WELCOME, PROFILE_UPDATED, GOODBYE).
 */
public class ActivityPage {

    private final Page page;

    public ActivityPage(Page page) {
        this.page = page;
    }

    public Locator heading() {
        return page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setName("Activity").setLevel(1));
    }

    /** Every notification addressed to this email. */
    public Locator notificationsFor(String email) {
        return page.getByTestId("notification-item").filter(new Locator.FilterOptions().setHasText(email));
    }

    /** The notification of one NotificationType (e.g. WELCOME) for this email, matched on the data-type attribute. */
    public Locator notificationFor(String email, String type) {
        return notificationsFor(email).and(page.locator("[data-type=\"" + type + "\"]"));
    }
}
