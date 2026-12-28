package com.amigoscode.e2e.support;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;

/**
 * Starts the {@link FullStack} lazily on first use and stores it in the ROOT context store,
 * so every test class in the run shares one instance. JUnit closes {@link AutoCloseable}
 * values in the root store when the whole run ends: no static singletons, no shutdown hooks.
 */
public class FullStackExtension implements ParameterResolver {

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(FullStackExtension.class);

    public static FullStack stack(ExtensionContext context) {
        return context.getRoot().getStore(NAMESPACE)
                .computeIfAbsent(FullStack.class,
                        key -> FullStack.start(E2EConfig.fromSystemProperties()),
                        FullStack.class);
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return parameterContext.getParameter().getType() == FullStack.class;
    }

    @Override
    public FullStack resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return stack(extensionContext);
    }
}
