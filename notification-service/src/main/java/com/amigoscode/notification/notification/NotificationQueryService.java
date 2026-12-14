package com.amigoscode.notification.notification;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Query side (read-only). readOnly = true lets Hibernate skip dirty checking/flushes
 * and lets the JDBC driver/DB optimise the transaction.
 */
@Service
@Transactional(readOnly = true)
public class NotificationQueryService {

    static final int MAX_PAGE_SIZE = 100;

    private final NotificationRepository repository;

    public NotificationQueryService(NotificationRepository repository) {
        this.repository = repository;
    }

    public List<NotificationResponse> findAll(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        return repository.findAllByOrderBySentAtDescIdDesc(PageRequest.of(safePage, safeSize))
                .stream()
                .map(NotificationResponse::from)
                .toList();
    }

    public List<NotificationResponse> findByCustomerId(Long customerId) {
        return repository.findByCustomerIdOrderBySentAtDescIdDesc(customerId)
                .stream()
                .map(NotificationResponse::from)
                .toList();
    }
}
