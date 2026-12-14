package com.amigoscode.assistant;

import com.amigoscode.assistant.course.CourseIngestService;
import com.amigoscode.assistant.support.AbstractIntegrationTest;
import com.amigoscode.assistant.support.BackendJwt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ask the course end to end, without an LLM: real corpus, real model, real SQL, retrieval-only answer.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "assistant.corpus.path=../tutorial")
class AssistantApplicationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private CourseIngestService ingestService;

    @Test
    void asksTheRealCourseAndGetsSourcesWithDeepLinks() throws Exception {
        ingestService.ingest();
        String token = BackendJwt.issueToken("jamila@amigoscode.com", List.of("ROLE_USER"));

        mockMvc.perform(post("/api/v1/assistant/ask").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"How do I make a checked exception roll back the transaction?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.llmConfigured").value(false))
                .andExpect(jsonPath("$.outcome").value("RETRIEVAL_ONLY"))
                .andExpect(jsonPath("$.sources[0].url").value(org.hamcrest.Matchers.containsString(".html#")))
                .andExpect(jsonPath("$.sources[*].chapterFile").value(org.hamcrest.Matchers.hasItem("05-transactions.html")));
    }

    @Test
    void servesTheTutorialSoCitationsCanBeOpened() throws Exception {
        mockMvc.perform(get("/tutorial/05-transactions.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("<article class=\"lesson\">")));
    }

    @Test
    void healthIsPublic() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
