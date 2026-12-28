package com.amigoscode.notification.notification;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationQueryService queryService;

    public NotificationController(NotificationQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * Newest first. Optional paging: {@code ?page=0&size=20} (size capped at 100).
     */
    @GetMapping
    public List<NotificationResponse> getNotifications(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queryService.findAll(page, size);
    }

    @GetMapping("/customers/{customerId}")
    public List<NotificationResponse> getNotificationsForCustomer(@PathVariable Long customerId) {
        return queryService.findByCustomerId(customerId);
    }
}
