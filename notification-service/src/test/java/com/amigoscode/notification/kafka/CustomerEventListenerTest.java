package com.amigoscode.notification.kafka;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.notification.NotificationService;
import io.micrometer.observation.tck.TestObservationRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.amigoscode.notification.support.TestEvents.event;
import static io.micrometer.observation.tck.TestObservationRegistryAssert.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;

/**
 * Testing an Observation without a collector: TestObservationRegistry records every
 * observation in memory and comes with AssertJ assertions.
 */
@ExtendWith(MockitoExtension.class)
class CustomerEventListenerTest {

    @Mock
    private NotificationService notificationService;

    private final TestObservationRegistry registry = TestObservationRegistry.create();

    @Test
    void processingIsWrappedInANotificationProcessObservation() {
        CustomerEventListener underTest = new CustomerEventListener(notificationService, registry);
        CustomerEvent event = event(CustomerEventType.CUSTOMER_REGISTERED);

        underTest.onCustomerEvent(event, "1");

        verify(notificationService).handle(event);
        assertThat(registry)
                .hasObservationWithNameEqualTo("notification.process")
                .that()
                .hasContextualNameEqualTo("process CUSTOMER_REGISTERED")
                .hasLowCardinalityKeyValue("event.type", "CUSTOMER_REGISTERED")
                .hasHighCardinalityKeyValue("event.id", event.eventId().toString())
                .hasBeenStarted()
                .hasBeenStopped();
    }

    @Test
    void failuresAreRecordedOnTheObservationAndStillPropagate() {
        CustomerEventListener underTest = new CustomerEventListener(notificationService, registry);
        CustomerEvent event = event(CustomerEventType.CUSTOMER_DELETED);
        willThrow(new IllegalStateException("SMTP down")).given(notificationService).handle(event);

        // the exception must still reach the Kafka container (-> retry -> DLT)
        assertThatThrownBy(() -> underTest.onCustomerEvent(event, "1"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(registry)
                .hasObservationWithNameEqualTo("notification.process")
                .that()
                .hasError()
                .hasBeenStopped();
    }
}
