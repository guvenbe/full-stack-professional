package com.amigoscode.notification.notification;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Pattern: Repository (Spring Data derives the queries from the method names). */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    boolean existsByEventId(UUID eventId);

    List<Notification> findAllByOrderBySentAtDescIdDesc(Pageable pageable);

    List<Notification> findByCustomerIdOrderBySentAtDescIdDesc(Long customerId);
}
