package com.teampulse.identity.application.importing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvParserTest {

    @Test
    void parsesQuotedFieldsEscapedQuotesAndMixedLineEndings() {
        String csv = "employee_no,display_name\r\nE1,\"Doe, Jane\"\nE2,\"Say \"\"hi\"\"\"\n\n";

        List<List<String>> rows = CsvParser.parse(csv);

        assertThat(rows).containsExactly(
                List.of("employee_no", "display_name"),
                List.of("E1", "Doe, Jane"),
                List.of("E2", "Say \"hi\""));
    }

    @Test
    void handlesAMissingTrailingNewline() {
        assertThat(CsvParser.parse("a,b\n1,2")).containsExactly(List.of("a", "b"), List.of("1", "2"));
    }

    @Test
    void rejectsUnterminatedQuotes() {
        assertThatThrownBy(() -> CsvParser.parse("a\n\"unterminated")).isInstanceOf(IllegalArgumentException.class);
    }
}
