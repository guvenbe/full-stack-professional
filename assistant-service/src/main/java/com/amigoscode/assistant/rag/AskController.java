package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.course.CourseIngestService;
import com.amigoscode.assistant.course.IngestReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executor;

@RestController
@RequestMapping("/api/v1/assistant")
public class AskController {

    private static final Logger log = LoggerFactory.getLogger(AskController.class);
    static final int MAX_QUESTION_LENGTH = 1_000;

    private final AskService askService;
    private final CourseIngestService ingestService;
    private final Executor streamExecutor;

    public AskController(AskService askService, CourseIngestService ingestService,
                         @Qualifier("assistantStreamExecutor") Executor streamExecutor) {
        this.askService = askService;
        this.ingestService = ingestService;
        this.streamExecutor = streamExecutor;
    }

    @PostMapping("/ask")
    public AskResponse ask(@RequestBody AskRequest request) {
        return askService.ask(validate(request == null ? null : request.question()));
    }

    /**
     * Server-Sent Events: one long HTTP response, {@code text/event-stream}, events separated by a
     * blank line:
     * <pre>
     * event: delta    data: {"text":"Flyway owns "}     (many)
     * event: sources  data: {...the full AskResponse...} (once, at the end)
     * event: done     data: {}
     * </pre>
     * The work runs on another thread (a virtual thread in production) so the servlet thread is
     * released while Claude is typing.
     */
    @GetMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter askStream(@RequestParam("q") String q) {
        String question = validate(q);
        SseEmitter emitter = new SseEmitter(Duration.ofMinutes(3).toMillis());
        streamExecutor.execute(() -> {
            try {
                AskResponse response = askService.askStreaming(question, delta -> send(emitter, "delta", Map.of("text", delta)));
                send(emitter, "sources", response);
                send(emitter, "done", Map.of());
                emitter.complete();
            } catch (ClientGoneException e) {
                log.debug("SSE client went away");
            } catch (RuntimeException e) {
                log.warn("Streaming answer failed", e);
                try {
                    send(emitter, "error", Map.of("message", "The assistant failed to answer. Please try again."));
                    emitter.complete();
                } catch (ClientGoneException ignored) {
                    // nothing left to tell anyone
                }
            }
        });
        return emitter;
    }

    @PostMapping("/reindex")
    public IngestReport reindex() {
        return ingestService.ingest();
    }

    private static String validate(String question) {
        if (question == null || question.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "question must not be blank");
        }
        if (question.length() > MAX_QUESTION_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "question must be at most " + MAX_QUESTION_LENGTH + " characters");
        }
        return question.strip();
    }

    private static void send(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            throw new ClientGoneException(e);
        }
    }

    static final class ClientGoneException extends RuntimeException {
        ClientGoneException(Throwable cause) {
            super(cause);
        }
    }
}
