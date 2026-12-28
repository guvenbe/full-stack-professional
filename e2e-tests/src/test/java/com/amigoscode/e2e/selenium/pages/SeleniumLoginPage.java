package com.amigoscode.e2e.selenium.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

public class SeleniumLoginPage extends SeleniumPage {

    public SeleniumLoginPage(WebDriver driver, String baseUrl) {
        super(driver, baseUrl);
    }

    public WebElement heading() {
        return visible(By.xpath("//h2[normalize-space()='Sign in to your account']"));
    }

    public SeleniumDashboardPage loginAs(String email, String password) {
        type(inputByLabel("Email"), email);
        type(inputByLabel("Password"), password);
        clickable(buttonWithText("Login")).click();
        return new SeleniumDashboardPage(driver, baseUrl);
    }
}
