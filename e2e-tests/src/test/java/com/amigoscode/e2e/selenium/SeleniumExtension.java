package com.amigoscode.e2e.selenium;

import com.amigoscode.e2e.support.FullStackExtension;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.testcontainers.selenium.BrowserWebDriverContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * A fresh {@link WebDriver} per test, from one of two providers:
 * <ul>
 *   <li>default: the local Chrome, headless; Selenium Manager (built into Selenium 4.6+)
 *       downloads the matching chromedriver automatically,</li>
 *   <li>{@code -De2e.selenium.container=true}: Chrome inside a Testcontainers
 *       {@link BrowserWebDriverContainer} (selenium/standalone-chromium); identical on every
 *       machine and CI runner, no local browser needed. The browser reaches the host-run
 *       frontend/APIs via host.testcontainers.internal.</li>
 * </ul>
 * Screenshot on failure goes to {@code target/screenshots/}.
 */
public class SeleniumExtension implements BeforeEachCallback, AfterEachCallback, AfterAllCallback, ParameterResolver {

    // selenium/standalone-chromium is multi-arch (arm64 + amd64); standalone-chrome is amd64 only.
    // Testcontainers validates image names, so declare it a compatible substitute.
    static final DockerImageName SELENIUM_IMAGE = DockerImageName.parse("selenium/standalone-chromium:156.0")
            .asCompatibleSubstituteFor("selenium/standalone-chrome");

    private BrowserWebDriverContainer browserContainer;
    private WebDriver driver;

    @Override
    public void beforeEach(ExtensionContext context) {
        var config = FullStackExtension.stack(context).config();
        var options = new ChromeOptions().addArguments("--window-size=1400,1000");
        if (config.seleniumContainer()) {
            if (browserContainer == null) {
                browserContainer = new BrowserWebDriverContainer(SELENIUM_IMAGE);
                browserContainer.start();
            }
            driver = new RemoteWebDriver(browserContainer.getSeleniumAddress(), options);
        } else {
            if (config.headless()) {
                options.addArguments("--headless=new");
            }
            driver = new ChromeDriver(options);
        }
        driver.manage().window().setSize(new Dimension(1400, 1000));
    }

    @Override
    public void afterEach(ExtensionContext context) throws Exception {
        if (driver == null) {
            return; // the driver never started (e.g. the browser image could not be pulled)
        }
        try {
            if (context.getExecutionException().isPresent()) {
                Path target = FullStackExtension.stack(context).config().outputDir()
                        .resolve("screenshots/" + context.getRequiredTestClass().getSimpleName()
                                + "." + context.getRequiredTestMethod().getName() + ".png");
                Files.createDirectories(target.getParent());
                Path shot = ((TakesScreenshot) driver).getScreenshotAs(OutputType.FILE).toPath();
                Files.copy(shot, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            driver.quit();
            driver = null;
        }
    }

    @Override
    public void afterAll(ExtensionContext context) {
        if (browserContainer != null) {
            browserContainer.stop();
        }
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return parameterContext.getParameter().getType() == WebDriver.class;
    }

    @Override
    public WebDriver resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return driver;
    }
}
