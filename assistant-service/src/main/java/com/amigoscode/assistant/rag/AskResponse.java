package com.amigoscode.assistant.rag;

import java.util.List;

public record AskResponse(String question, String answer, GeneratedAnswer.Outcome outcome, String model,
                          boolean llmConfigured, List<SourceRef> sources) {
}
