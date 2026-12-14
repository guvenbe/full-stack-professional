package com.amigoscode.customer.event;

import com.amigoscode.outbox.OutboxMessage;
import com.amigoscode.outbox.OutboxRepository;
import com.amigoscode.outbox.OutboxTracing;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CustomerEventOutboxTest {

    @Mock
    private OutboxRepository outboxRepository;
    @Mock
    private OutboxTracing outboxTracing;

    @Test
    void appendWritesAnOutboxRowKeyedByCustomerId() {
        JsonMapper jsonMapper = JsonMapper.builder().build();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        CustomerEventOutbox underTest = new CustomerEventOutbox(outboxRepository, jsonMapper,
                outboxTracing, meterRegistry);
        given(outboxTracing.currentTraceParent())
                .willReturn("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        CustomerEvent event = new CustomerEvent(UUID.randomUUID(), CustomerEventType.CUSTOMER_DELETED,
                7, "Ali", "ali@amigoscode.com", Instant.parse("2026-03-01T08:00:00Z"));

        underTest.append(event);

        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);
        verify(outboxRepository).insert(captor.capture());
        OutboxMessage message = captor.getValue();

        assertThat(message.id()).isEqualTo(event.eventId());           // outbox id = eventId
        assertThat(message.aggregateType()).isEqualTo("Customer");
        assertThat(message.aggregateId()).isEqualTo("7");               // Kafka key
        assertThat(message.eventType()).isEqualTo("CUSTOMER_DELETED");
        assertThat(jsonMapper.readValue(message.payload(), CustomerEvent.class)).isEqualTo(event);
        assertThat(message.traceParent())                               // trace survives the outbox
                .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        // a deletion is not a registration
        assertThat(meterRegistry.get("customers.registered").counter().count()).isZero();
    }

    @Test
    void registrationIsCounted() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        CustomerEventOutbox underTest = new CustomerEventOutbox(outboxRepository,
                JsonMapper.builder().build(), outboxTracing, meterRegistry);

        underTest.append(CustomerEvent.of(CustomerEventType.CUSTOMER_REGISTERED, 8, "Ana", "ana@amigoscode.com"));

        // no transaction in a unit test -> counted immediately (in the app: after commit)
        assertThat(meterRegistry.get("customers.registered").counter().count()).isEqualTo(1.0);
    }
}
