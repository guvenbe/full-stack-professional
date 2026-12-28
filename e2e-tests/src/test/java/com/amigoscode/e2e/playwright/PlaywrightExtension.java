package com.amigoscode.e2e.playwright;

import com.amigoscode.e2e.support.FullStackExtension;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Tracing;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;

import java.nio.file.Path;

/**
 * Playwright lifecycle, the way the official docs recommend for JUnit:
 * <ul>
 *   <li>one {@link Playwright} + {@link Browser} per test class (expensive: a browser process),</li>
 *   <li>a fresh {@link BrowserContext} + {@link Page} per test (cheap: an incognito-like profile,
 *       so no cookies/localStorage leak between tests),</li>
 *   <li>tracing ON for every test, but the trace is only SAVED when the test failed:
 *       {@code target/playwright-traces/<Class>.<method>.zip}, open with
 *       {@code mvn exec:java -Dexec.args="show-trace target/playwright-traces/....zip"} or trace.playwright.dev.</li>
 * </ul>
 * Tests just declare a {@link Page} parameter.
 */
public class PlaywrightExtension implements BeforeAllCallback, AfterAllCallback,
        BeforeEachCallback, AfterEachCallback, ParameterResolver {

    private Playwright playwright;
    private Browser browser;
    private BrowserContext context;
    private Page page;

    @Override
    public void beforeAll(ExtensionContext extensionContext) {
        FullStackExtension.stack(extensionContext); // boot the system before the browser
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                .setHeadless(FullStackExtension.stack(extensionContext).config().headless()));
    }

    @Override
    public void beforeEach(ExtensionContext extensionContext) {
        var stack = FullStackExtension.stack(extensionContext);
        context = browser.newContext(new Browser.NewContextOptions()
                .setBaseURL(stack.frontendUrl())
                .setViewportSize(1400, 1000)); // >= Chakra's "md" breakpoint: desktop sidebar visible
        context.tracing().start(new Tracing.StartOptions()
                .setScreenshots(true)
                .setSnapshots(true)
                .setTitle(extensionContext.getDisplayName()));
        page = context.newPage();
    }

    @Override
    public void afterEach(ExtensionContext extensionContext) {
        boolean failed = extensionContext.getExecutionException().isPresent();
        Path outputDir = FullStackExtension.stack(extensionContext).config().outputDir();
        String name = extensionContext.getRequiredTestClass().getSimpleName()
                + "." + extensionContext.getRequiredTestMethod().getName();
        if (failed) {
            page.screenshot(new Page.ScreenshotOptions()
                    .setPath(outputDir.resolve("screenshots/" + name + ".png"))
                    .setFullPage(true));
            context.tracing().stop(new Tracing.StopOptions()
                    .setPath(outputDir.resolve("playwright-traces/" + name + ".zip")));
        } else {
            context.tracing().stop(); // discard: passing tests leave nothing behind
        }
        context.close();
    }

    @Override
    public void afterAll(ExtensionContext extensionContext) {
        if (browser != null) {
            browser.close();
        }
        if (playwright != null) {
            playwright.close();
        }
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return parameterContext.getParameter().getType() == Page.class;
    }

    @Override
    public Page resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return page;
    }
}
