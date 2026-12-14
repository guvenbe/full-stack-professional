package com.amigoscode.assistant.rag;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * "Could the Anthropic SDK find credentials?" without making a request (and without reading any
 * secret). The SDK's {@code fromEnv()} looks for ANTHROPIC_API_KEY / ANTHROPIC_AUTH_TOKEN and for a
 * profile written by {@code ant auth login} under ~/.config/anthropic (or $ANTHROPIC_CONFIG_DIR).
 * We only check that one of those exists.
 */
public class CredentialsDetector {

    private final Map<String, String> env;
    private final Path home;

    public CredentialsDetector(Map<String, String> env, Path home) {
        this.env = env;
        this.home = home;
    }

    public static CredentialsDetector system() {
        return new CredentialsDetector(System.getenv(), Path.of(System.getProperty("user.home")));
    }

    public boolean credentialsPresent() {
        if (notBlank(env.get("ANTHROPIC_API_KEY")) || notBlank(env.get("ANTHROPIC_AUTH_TOKEN"))) {
            return true;
        }
        Path configDir = notBlank(env.get("ANTHROPIC_CONFIG_DIR"))
                ? Path.of(env.get("ANTHROPIC_CONFIG_DIR"))
                : home.resolve(".config").resolve("anthropic");
        String profile = notBlank(env.get("ANTHROPIC_PROFILE")) ? env.get("ANTHROPIC_PROFILE") : "default";
        return Files.isRegularFile(configDir.resolve("credentials").resolve(profile + ".json"));
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
