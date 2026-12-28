package com.amigoscode.notification.notification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class NotificationQueryServiceTest {

    @Mock
    private NotificationRepository repository;

    @InjectMocks
    private NotificationQueryService underTest;

    @ParameterizedTest(name = "page={0}, size={1} -> PageRequest({2}, {3})")
    @CsvSource({
            "0,   20,  0, 20",
            "2,   5,   2, 5",
            "-1,  20,  0, 20",   // negative page -> first page
            "0,   0,   0, 1",    // size at least 1
            "0,   500, 0, 100"   // size capped
    })
    void pagingIsSanitised(int page, int size, int expectedPage, int expectedSize) {
        underTest.findAll(page, size);

        verify(repository).findAllByOrderBySentAtDescIdDesc(PageRequest.of(expectedPage, expectedSize));
    }

    @Test
    void findByCustomerMapsEntitiesToDtos() {
        var entity = new Notification(java.util.UUID.randomUUID(), 3L, "a@b.com", "Ana",
                NotificationType.WELCOME, "s", "m", java.time.Instant.EPOCH);
        org.mockito.BDDMockito.given(repository.findByCustomerIdOrderBySentAtDescIdDesc(3L))
                .willReturn(List.of(entity));

        assertThat(underTest.findByCustomerId(3L))
                .singleElement()
                .satisfies(dto -> {
                    assertThat(dto.customerId()).isEqualTo(3L);
                    assertThat(dto.recipientName()).isEqualTo("Ana");
                    assertThat(dto.type()).isEqualTo(NotificationType.WELCOME);
                });
    }
}
