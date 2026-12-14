package com.amigoscode.e2e.selenium.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

public class SeleniumDashboardPage extends SeleniumPage {

    public SeleniumDashboardPage(WebDriver driver, String baseUrl) {
        super(driver, baseUrl);
    }

    public WebElement heading() {
        return visible(By.xpath("//h1[normalize-space()='Dashboard']"));
    }

    public WebElement accountMenu() {
        return visible(By.cssSelector("[data-testid='account-menu']"));
    }

    public SeleniumLoginPage signOut() {
        clickable(By.cssSelector("[data-testid='account-menu']")).click();
        clickable(By.xpath("//*[@role='menuitem'][normalize-space()='Sign out']")).click();
        return new SeleniumLoginPage(driver, baseUrl);
    }

    public SeleniumCustomersPage goToCustomers() {
        // two navs exist (desktop sidebar + closed mobile drawer): elementToBeClickable
        // on a locator would pick the first match, visible or not, so pick the visible one
        wait.until(d -> d.findElements(By.xpath(
                        "//nav[@aria-label='Main navigation']//a[contains(normalize-space(), 'Customers')]"))
                .stream().filter(WebElement::isDisplayed).findFirst().orElse(null))
                .click();
        return new SeleniumCustomersPage(driver, baseUrl);
    }
}
