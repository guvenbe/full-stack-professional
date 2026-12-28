package com.amigoscode.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit test with a REAL OpenTelemetry SDK (no exporter, nothing leaves the JVM):
 * the captured value must be a valid W3C traceparent of the span in scope.
 * <p>
 * Gotcha: an SdkTracerProvider WITHOUT any span processor hands out a no-op tracer
 * (all-zero, invalid span ids), so we register a do-nothing processor.
 */
class OutboxTracingTest {

    private final SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
            .addSpanProcessor(new DiscardingSpanProcessor())
            .build();
    private final io.opentelemetry.api.trace.Tracer otelTracer = tracerProvider.get("test");
    private final Tracer tracer = new OtelTracer(otelTracer, new OtelCurrentTraceContext(), event -> { });
    private final OutboxTracing underTest = new OutboxTracing(tracer,
            new OtelPropagator(ContextPropagators.create(W3CTraceContextPropagator.getInstance()), otelTracer));

    @AfterEach
    void tearDown() {
        tracerProvider.close();
    }

    @Test
    void capturesTheW3cTraceparentOfTheCurrentSpan() {
        Span span = tracer.nextSpan().name("POST /api/v1/customers").start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {

            String traceParent = underTest.currentTraceParent();

            // version - trace-id (32 hex) - parent span-id (16 hex) - flags.
            // flags is a bit field: 01 = sampled, 02 = "trace-id is random" (W3C Trace Context
            // level 2, set by OTel SDK 1.68), so we typically see 03.
            assertThat(traceParent)
                    .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}")
                    .startsWith("00-%s-%s-".formatted(span.context().traceId(), span.context().spanId()));
            assertThat(Integer.parseInt(traceParent.substring(53), 16) & 0x01)
                    .as("sampled flag").isEqualTo(1);
        } finally {
            span.end();
        }
    }

    @Test
    void returnsNullWhenNoSpanIsInScope() {
        assertThat(underTest.currentTraceParent()).isNull();
    }

    private static final class DiscardingSpanProcessor implements SpanProcessor {
        @Override public void onStart(Context parentContext, ReadWriteSpan span) { }
        @Override public boolean isStartRequired() { return false; }
        @Override public void onEnd(ReadableSpan span) { }
        @Override public boolean isEndRequired() { return false; }
    }
}
