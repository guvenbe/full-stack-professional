package com.amigoscode.e2e.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.TimeUnit;

/**
 * Meta-annotation for every end-to-end test class: tag "e2e" (failsafe runs only that group),
 * the shared full stack, and a hard per-test timeout so a hung browser can't block CI forever.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Tag("e2e")
@ExtendWith(FullStackExtension.class)
@Timeout(value = 3, unit = TimeUnit.MINUTES)
public @interface E2ETest {
}
