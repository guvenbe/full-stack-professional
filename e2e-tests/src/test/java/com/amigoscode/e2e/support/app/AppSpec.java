package com.amigoscode.e2e.support.app;

import java.nio.file.Path;
import java.util.Map;

/**
 * What to run, independent of how: the production fat jar plus its environment variables.
 * Configuration goes in through env vars only, exactly like in a real deployment (12-factor).
 *
 * @param name network alias / log file name, e.g. "backend"
 * @param jar  the Spring Boot fat jar built by the app's own Maven build
 * @param env  SPRING_DATASOURCE_URL, KAFKA_BOOTSTRAP_SERVERS, JWT_SECRET, ...
 */
public record AppSpec(String name, Path jar, Map<String, String> env) {

    public static final String HEALTH_PATH = "/actuator/health";
}
