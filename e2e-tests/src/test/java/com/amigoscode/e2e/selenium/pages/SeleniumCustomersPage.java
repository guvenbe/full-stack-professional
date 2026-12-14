package com.amigoscode.e2e.selenium.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

public class SeleniumCustomersPage extends SeleniumPage {

    public SeleniumCustomersPage(WebDriver driver, String baseUrl) {
        super(driver, baseUrl);
    }

    /** Waits until the card of this customer is visible and returns it. */
    public WebElement card(String email) {
        return visible(cardLocator(email));
    }

    public String cardName(String email) {
        return card(email).findElement(By.cssSelector("h2, h3, h4")).getText();
    }

    private static By cardLocator(String email) {
        return By.xpath("//*[@data-testid='customer-card'][.//*[normalize-space()='" + email + "']]");
    }
}
