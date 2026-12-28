package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.course.CourseIngestService;
import com.amigoscode.assistant.course.IngestReport;
import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.security.CorsProperties;
import com.amigoscode.assistant.security.JwtProperties;
import com.amigoscode.assistant.security.SecurityConfig;
import com.amigoscode.assistant.support.SyncStreamExecutor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AskController.class)
@Import({SecurityConfig.class, SyncStreamExecutor.class})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class, AssistantProperties.class})
class AskControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AskService askService;
    @MockitoBean
    private CourseIngestService ingestService;

    private static AskResponse response(String answer) {
        return new AskResponse("How do I roll back?", answer, GeneratedAnswer.Outcome.ANSWERED, "claude-opus-5-5", true,
                List.of(new SourceRef(1, "05-transactions.html", "rollback", "Chapter 5: Transactions › Rollback rules",
                        "05-transactions.html#rollback", "@Transactional rolls back...", true)));
    }

    @Test
    void askRequiresAToken() throws Exception {
        mockMvc.perform(post("/api/v1/assistant/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"hi\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
        verifyNoInteractions(askService);
    }

    @Test
    void askReturnsTheAnswerWithSources() throws Exception {
        given(askService.ask("How do I roll back?")).willReturn(response("Use rollbackFor [1]."));

        mockMvc.perform(post("/api/v1/assistant/ask").with(jwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"  How do I roll back?  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Use rollbackFor [1]."))
                .andExpect(jsonPath("$.llmConfigured").value(true))
                .andExpect(jsonPath("$.sources[0].index").value(1))
                .andExpect(jsonPath("$.sources[0].chapterFile").value("05-transactions.html"))
                .andExpect(jsonPath("$.sources[0].sectionId").value("rollback"))
                .andExpect(jsonPath("$.sources[0].url").value("05-transactions.html#rollback"))
                .andExpect(jsonPath("$.sources[0].cited").value(true));
    }

    @Test
    void blankAndHugeQuestionsAreRejected() throws Exception {
        mockMvc.perform(post("/api/v1/assistant/ask").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"   \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/assistant/ask/stream").param("q", "x".repeat(AskController.MAX_QUESTION_LENGTH + 1))
                        .with(jwt()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(askService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void streamSendsDeltasThenSourcesThenDone() throws Exception {
        given(askService.askStreaming(eq("How do I roll back?"), any())).willAnswer(inv -> {
            Consumer<String> onDelta = inv.getArgument(1);
            onDelta.accept("Use ");
            onDelta.accept("rollbackFor\n[1].");
            return response("Use rollbackFor\n[1].");
        });

        MvcResult started = mockMvc.perform(get("/api/v1/assistant/ask/stream").param("q", "How do I roll back?")
                        .with(jwt()))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM));

        String body = started.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).contains("event:delta\ndata: {\"text\":\"Use \"}\n\n");
        // a newline inside the text survives because the data is JSON, not raw text
        assertThat(body).contains("event:delta\ndata: {\"text\":\"rollbackFor\\n[1].\"}\n\n");
        assertThat(body).contains("event:sources\ndata: {\"question\":\"How do I roll back?\"");
        assertThat(body).contains("\"url\":\"05-transactions.html#rollback\"");
        assertThat(body.indexOf("event:delta")).isLessThan(body.indexOf("event:sources"));
        assertThat(body.indexOf("event:sources")).isLessThan(body.indexOf("event:done"));
    }

    @Test
    void streamReportsFailuresAsAnErrorEvent() throws Exception {
        given(askService.askStreaming(eq("boom"), any())).willThrow(new IllegalStateException("db down"));

        MvcResult started = mockMvc.perform(get("/api/v1/assistant/ask/stream").param("q", "boom").with(jwt()))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(started)).andExpect(status().isOk());

        assertThat(started.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .contains("event:error")
                .doesNotContain("db down"); // internal details stay in the log
    }

    @Test
    void streamRequiresAToken() throws Exception {
        mockMvc.perform(get("/api/v1/assistant/ask/stream").param("q", "hi"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reindexReturnsTheReport() throws Exception {
        given(ingestService.ingest()).willReturn(new IngestReport(14, 420, 0, 420, 0, 812));

        mockMvc.perform(post("/api/v1/assistant/reindex").with(jwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files").value(14))
                .andExpect(jsonPath("$.inserted").value(0))
                .andExpect(jsonPath("$.unchanged").value(420));
    }

    @Test
    void corsPreflightForPostFromTheReactDevServer() throws Exception {
        mockMvc.perform(options("/api/v1/assistant/ask")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void corsPreflightFromUnknownOriginIsRejected() throws Exception {
        mockMvc.perform(options("/api/v1/assistant/ask")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }
}
