package com.teampulse.web.pagination;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Opaque keyset cursor for the stable sort {@code createdAt desc, id desc} (Backend.md §8.1).
 * Encoded as URL-safe Base64 of {@code <epochMicros>:<uuid>}; clients must treat it as opaque.
 *
 * @param createdAt creation time of the last item on the previous page
 * @param id        id of the last item on the previous page (tie-breaker)
 */
public record Cursor(Instant createdAt, UUID id) {

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    /** Encodes this cursor for the {@code nextCursor} response field. */
    public String encode() {
        long micros = Math.addExact(Math.multiplyExact(createdAt.getEpochSecond(), 1_000_000L),
                createdAt.getNano() / 1_000L);
        return ENCODER.encodeToString((micros + ":" + id).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodes a client-supplied cursor.
     *
     * @throws InvalidRequestException (400) if the cursor is malformed or tampered with
     */
    public static Cursor decode(String encoded) {
        try {
            String raw = new String(DECODER.decode(encoded), StandardCharsets.UTF_8);
            int sep = raw.indexOf(':');
            long micros = Long.parseLong(raw.substring(0, sep));
            Instant createdAt = Instant.ofEpochSecond(Math.floorDiv(micros, 1_000_000L),
                    Math.floorMod(micros, 1_000_000L) * 1_000L);
            return new Cursor(createdAt, UUID.fromString(raw.substring(sep + 1)));
        } catch (RuntimeException ex) {
            throw new InvalidRequestException("cursor", "Malformed cursor");
        }
    }
}
