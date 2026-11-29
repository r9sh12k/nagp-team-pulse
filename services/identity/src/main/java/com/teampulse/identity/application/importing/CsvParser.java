package com.teampulse.identity.application.importing;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal RFC 4180 CSV parser (quoted fields, escaped quotes, CRLF or LF line endings). The HRIS
 * export is small and well-formed enough that a dependency is not justified.
 */
public final class CsvParser {

    private CsvParser() {
    }

    /**
     * Parses CSV text into rows of fields.
     *
     * @throws IllegalArgumentException on an unterminated quoted field
     */
    public static List<List<String>> parse(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"' && field.isEmpty()) {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString().trim());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString().trim());
                field.setLength(0);
                addIfNotBlank(rows, row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("Unterminated quoted field");
        }
        if (!field.isEmpty() || !row.isEmpty()) {
            row.add(field.toString().trim());
            addIfNotBlank(rows, row);
        }
        return rows;
    }

    private static void addIfNotBlank(List<List<String>> rows, List<String> row) {
        boolean blank = row.stream().allMatch(String::isEmpty);
        if (!blank) {
            rows.add(row);
        }
    }
}
