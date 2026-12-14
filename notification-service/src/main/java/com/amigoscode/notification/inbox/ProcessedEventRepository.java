package com.amigoscode.notification.inbox;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Pattern: Repository. */
public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, UUID> {
}
