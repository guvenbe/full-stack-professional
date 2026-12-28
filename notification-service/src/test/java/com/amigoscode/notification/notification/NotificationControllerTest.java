package com.amigoscode.notification.notification;

import com.amigoscode.notification.security.CorsProperties;
import com.amigoscode.notification.security.JwtProperties;
import com.amigoscode.notification.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web slice: only the controller + Spring Security + MVC. The service is mocked.
 * {@code jwt()} puts an already-authenticated JWT into the security context, so we test
 * OUR rules (which URLs need a token) without having to sign a real token.
 */
@WebMvcTest(NotificationController.class)
@Import(SecurityConfig.class)
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
class NotificationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NotificationQueryService queryService;

    private static NotificationResponse response(long id, long customerId, NotificationType type) {
        return new NotificationResponse(id, UUID.randomUUID(), customerId, "jamila@amigoscode.com",
                "Jamila", type, "subject " + id, "message " + id, Instant.parse("2026-12-13T10:15:30Z"));
    }

    @Test
    void returns401WithoutToken() throws Exception {
        mockMvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized())
                // Spring Security 7 also advertises RFC 9728 resource metadata in this header
                .andExpect(header().string("WWW-Authenticate", org.hamcrest.Matchers.startsWith("Bearer")));

        verifyNoInteractions(queryService);
    }

    @Test
    void returns401WithGarbageToken() throws Exception {
        mockMvc.perform(get("/api/v1/notifications").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listsNotificationsWithDefaultPaging() throws Exception {
        given(queryService.findAll(0, 20)).willReturn(List.of(
                response(2, 1, NotificationType.PROFILE_UPDATED),
                response(1, 1, NotificationType.WELCOME)));

        mockMvc.perform(get("/api/v1/notifications").with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[0].type").value("PROFILE_UPDATED"))
                .andExpect(jsonPath("$[1].type").value("WELCOME"))
                .andExpect(jsonPath("$[0].sentAt").value("2026-12-13T10:15:30Z"));
    }

    @Test
    void passesPagingParametersThrough() throws Exception {
        given(queryService.findAll(3, 5)).willReturn(List.of());

        mockMvc.perform(get("/api/v1/notifications").param("page", "3").param("size", "5")
                        .with(jwt().jwt(j -> j.subject("jamila@amigoscode.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        verify(queryService).findAll(3, 5);
    }

    @Test
    void listsNotificationsOfOneCustomer() throws Exception {
        given(queryService.findByCustomerId(42L)).willReturn(List.of(response(9, 42, NotificationType.GOODBYE)));

        mockMvc.perform(get("/api/v1/notifications/customers/{customerId}", 42).with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].customerId").value(42))
                .andExpect(jsonPath("$[0].type").value("GOODBYE"));
    }

    @Test
    void corsPreflightFromReactDevServerIsAllowed() throws Exception {
        mockMvc.perform(options("/api/v1/notifications")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "Authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void corsPreflightFromUnknownOriginIsRejected() throws Exception {
        mockMvc.perform(options("/api/v1/notifications")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
