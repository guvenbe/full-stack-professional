package com.amigoscode.assistant.activity;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.security.CorsProperties;
import com.amigoscode.assistant.security.JwtProperties;
import com.amigoscode.assistant.security.SecurityConfig;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ActivityController.class)
@Import(SecurityConfig.class)
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class, AssistantProperties.class})
class ActivityControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ActivityService activityService;

    @Test
    void searchNeedsAToken() throws Exception {
        mockMvc.perform(get("/api/v1/assistant/activity/search").param("q", "who left"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void searchReturnsHitsClosestFirst() throws Exception {
        UUID id = UUID.randomUUID();
        given(activityService.search("who left recently?", 5)).willReturn(List.of(
                new ActivityHit(id, 7, "CUSTOMER_DELETED", "Ali closed their account and left",
                        Instant.parse("2026-12-13T10:15:30Z"), 0.31)));

        mockMvc.perform(get("/api/v1/assistant/activity/search").param("q", " who left recently? ").with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventId").value(id.toString()))
                .andExpect(jsonPath("$[0].type").value("CUSTOMER_DELETED"))
                .andExpect(jsonPath("$[0].distance").value(0.31));
    }

    @Test
    void limitIsClamped() throws Exception {
        given(activityService.search("x", 50)).willReturn(List.of());
        mockMvc.perform(get("/api/v1/assistant/activity/search").param("q", "x").param("limit", "5000").with(jwt()))
                .andExpect(status().isOk());
        verify(activityService).search("x", 50);
    }

    @Test
    void blankQueryIsABadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/assistant/activity/search").param("q", "  ").with(jwt()))
                .andExpect(status().isBadRequest());
    }
}
