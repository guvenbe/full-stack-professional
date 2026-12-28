package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.config.AssistantProperties.Provider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AnswerGeneratorSelectionTest {

    @ParameterizedTest(name = "provider={0}, credentials={1} -> claude={2}")
    @CsvSource({
            "AUTO,           true,  true",
            "AUTO,           false, false",
            "CLAUDE,         false, true",
            "CLAUDE,         true,  true",
            "RETRIEVAL_ONLY, true,  false",
            "RETRIEVAL_ONLY, false, false"
    })
    void selectionRule(Provider provider, boolean credentials, boolean expectClaude) {
        assertThat(AnswerGeneratorConfig.useClaude(provider, credentials)).isEqualTo(expectClaude);
    }

    @Test
    void nullProviderMeansAuto() {
        assertThat(AnswerGeneratorConfig.useClaude(null, true)).isTrue();
        assertThat(AnswerGeneratorConfig.useClaude(null, false)).isFalse();
    }

    @Test
    void detectsApiKeyAndAuthToken(@TempDir Path home) {
        assertThat(new CredentialsDetector(Map.of("ANTHROPIC_API_KEY", "sk-ant-x"), home).credentialsPresent()).isTrue();
        assertThat(new CredentialsDetector(Map.of("ANTHROPIC_AUTH_TOKEN", "t"), home).credentialsPresent()).isTrue();
        assertThat(new CredentialsDetector(Map.of("ANTHROPIC_API_KEY", "  "), home).credentialsPresent()).isFalse();
        assertThat(new CredentialsDetector(Map.of(), home).credentialsPresent()).isFalse();
    }

    @Test
    void detectsAnAntLoginProfile(@TempDir Path home) throws Exception {
        Path creds = home.resolve(".config/anthropic/credentials");
        Files.createDirectories(creds);
        Files.writeString(creds.resolve("default.json"), "{}");

        assertThat(new CredentialsDetector(Map.of(), home).credentialsPresent()).isTrue();
        // a different profile name that has no file
        assertThat(new CredentialsDetector(Map.of("ANTHROPIC_PROFILE", "work"), home).credentialsPresent()).isFalse();
    }

    @Test
    void honoursAnthropicConfigDir(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("credentials"));
        Files.writeString(dir.resolve("credentials/default.json"), "{}");

        assertThat(new CredentialsDetector(Map.of("ANTHROPIC_CONFIG_DIR", dir.toString()), Path.of("/nowhere"))
                .credentialsPresent()).isTrue();
    }
}
