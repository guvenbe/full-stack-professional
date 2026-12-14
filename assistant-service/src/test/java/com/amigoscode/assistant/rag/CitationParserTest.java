package com.amigoscode.assistant.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class CitationParserTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "Flyway owns the schema [2].                    | [2]",
            "Both agree [1][3].                             | [1, 3]",
            "Listed [1, 3] and again [3].                   | [1, 3]",
            "A range [2-4].                                 | [2, 3, 4]",
            "An en dash range [4–2].                        | [2, 3, 4]",
            "Out of range [0] [6] [99] but [5] is fine.     | [5]",
            "No citations at all.                           | []",
            "Arrays like int[] or list[i] are not citations | []"
    })
    void findsCitedSourceNumbers(String answer, String expected) {
        assertThat(CitationParser.cited(answer, 5).toString()).isEqualTo(expected);
    }

    @Test
    void nullAnswer() {
        assertThat(CitationParser.cited(null, 3)).isEmpty();
    }
}
