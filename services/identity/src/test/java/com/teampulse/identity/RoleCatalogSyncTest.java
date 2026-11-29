package com.teampulse.identity;

import com.teampulse.security.Role;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The seeded role table must match the Role enum of tp-starter-security (scope levels included). */
class RoleCatalogSyncTest {

    private static final Pattern ROW = Pattern.compile("\\('([A-Z_]+)',\\s*'([A-Z,]+)'\\)");

    @Test
    void seededRolesMatchTheEnum() throws IOException {
        Map<String, String> seeded = new TreeMap<>();
        try (InputStream in = getClass().getResourceAsStream("/db/changelog/changes/006-seed-roles.sql")) {
            Matcher m = ROW.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            while (m.find()) {
                seeded.put(m.group(1), sorted(m.group(2)));
            }
        }

        Map<String, String> expected = Arrays.stream(Role.values())
                .filter(r -> r != Role.EMPLOYEE)
                .collect(Collectors.toMap(Enum::name,
                        r -> r.allowedScopeTypes().stream().map(Enum::name).sorted().collect(Collectors.joining(",")),
                        (a, b) -> a, TreeMap::new));

        assertThat(seeded).isEqualTo(expected);
    }

    private static String sorted(String csv) {
        return Arrays.stream(csv.split(",")).sorted().collect(Collectors.joining(","));
    }
}
