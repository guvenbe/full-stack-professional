package com.amigoscode.notification.observability;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;

/**
 * Ships our logs to Loki via OTLP.
 * <p>
 * Boot 4 auto-configures the OpenTelemetry SDK, including an OTLP log exporter, but it
 * does not know about Logback. The {@link OpenTelemetryAppender} is the bridge: every
 * Logback event becomes an OTel LogRecord - with the current trace_id/span_id attached,
 * which is what lets Grafana jump from a log line to its trace.
 * <p>
 * The Boot docs add the appender in logback-spring.xml; we attach it programmatically
 * instead, so Boot's default console logging (and {@code logging.structured.*}) stays
 * untouched and there is no XML to maintain. Only active when OTLP log export is enabled.
 */
@Component
@ConditionalOnBooleanProperty(name = "management.logging.export.otlp.enabled", matchIfMissing = true)
class OpenTelemetryLogAppenderConfig implements InitializingBean {

    private final OpenTelemetry openTelemetry;

    OpenTelemetryLogAppenderConfig(OpenTelemetry openTelemetry) {
        this.openTelemetry = openTelemetry;
    }

    @Override
    public void afterPropertiesSet() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        OpenTelemetryAppender appender = new OpenTelemetryAppender();
        appender.setContext(context);
        appender.setName("OTEL");
        appender.setOpenTelemetry(openTelemetry);
        // SLF4J 2 key/values (log.atInfo().addKeyValue("event.type", ...)) become log attributes,
        // which Loki stores as structured metadata you can filter on in LogQL
        appender.setCaptureKeyValuePairAttributes(true);
        appender.setCaptureExperimentalAttributes(true);   // thread.name / thread.id
        appender.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
    }
}
