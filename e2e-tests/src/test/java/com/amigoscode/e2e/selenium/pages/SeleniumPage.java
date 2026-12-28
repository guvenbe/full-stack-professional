package com.amigoscode.e2e.selenium.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;

/**
 * Base class for Selenium page objects. Selenium has no auto-waiting and no label/role
 * locators, so we build the two things every page needs: an explicit wait and
 * "find the input for this label" (label[for] → input#id).
 */
public abstract class SeleniumPage {

    protected final WebDriver driver;
    protected final WebDriverWait wait;
    protected final String baseUrl;

    protected SeleniumPage(WebDriver driver, String baseUrl) {
        this.driver = driver;
        this.baseUrl = baseUrl;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(10));
    }

    protected WebElement visible(By by) {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(by));
    }

    protected WebElement clickable(By by) {
        return wait.until(ExpectedConditions.elementToBeClickable(by));
    }

    /** The input labelled {@code label}, like Testing Library's getByLabelText. */
    protected WebElement inputByLabel(String label) {
        WebElement labelElement = visible(By.xpath("//label[normalize-space()='" + label + "']"));
        return visible(By.id(labelElement.getAttribute("for")));
    }

    protected static By buttonWithText(String text) {
        return By.xpath("//button[normalize-space()='" + text + "']");
    }

    protected void type(WebElement input, String text) {
        input.clear();
        input.sendKeys(text);
    }
}
