package com.amigoscode.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Carries the trace context ACROSS the outbox table.
 * <p>
 * Normally the trace context travels in-process (a ThreadLocal) and over the wire (the
 * {@code traceparent} header Kafka/HTTP instrumentation injects). The outbox breaks that
 * chain: the HTTP request only writes a row, and the relay sends it later, on a scheduler
 * thread, with no trace in scope. So we do by hand what instrumentation does on the wire:
 * <b>inject</b> the current context into a carrier (here: a String column) at write time,
 * and {@code OutboxRelay} <b>extracts</b> it again at send time.
 * <p>
 * Uses the vendor-neutral Micrometer Tracing API; the OTel bridge does the real work.
 * {@link ObjectProvider}: tests may run without tracing auto-configured -> no-op.
 */
@Component
public class OutboxTracing {

    static final String TRACEPARENT = "traceparent";

    private final Tracer tracer;
    private final Propagator propagator;

    @Autowired   // two constructors: tell Spring which one to use (the other is for unit tests)
    public OutboxTracing(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        this(tracer.getIfAvailable(() -> Tracer.NOOP), propagator.getIfAvailable(() -> Propagator.NOOP));
    }

    OutboxTracing(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /**
     * @return the current span's W3C traceparent ({@code 00-<traceId>-<spanId>-<flags>}),
     * or {@code null} if no span is in scope
     */
    public String currentTraceParent() {
        Span span = tracer.currentSpan();
        if (span == null || span.isNoop()) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(span.context(), carrier, Map::put);   // same code path as a Kafka/HTTP header
        return carrier.get(TRACEPARENT);
    }
}
