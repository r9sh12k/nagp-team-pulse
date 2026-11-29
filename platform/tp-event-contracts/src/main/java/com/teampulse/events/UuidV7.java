package com.teampulse.events;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/**
 * RFC 9562 UUID version 7 generator: 48-bit Unix-millisecond timestamp + 74 random bits.
 * Time-ordered ids keep B-tree inserts append-mostly and double as sortable event ids (ADR-012).
 *
 * <p>Thread-safe. Ids generated within the same millisecond are unique but not strictly ordered,
 * which is acceptable because ordering is always by {@code (created_at, id)}.
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Clock CLOCK = Clock.systemUTC();

    private UuidV7() {
    }

    /** A new UUIDv7 for the current instant. */
    public static UUID next() {
        return at(CLOCK.millis());
    }

    /** A new UUIDv7 for the given Unix-millisecond timestamp (exposed for tests). */
    public static UUID at(long epochMillis) {
        long randA = RANDOM.nextInt(1 << 12);
        long msb = (epochMillis & 0xFFFF_FFFF_FFFFL) << 16  // unix_ts_ms (48 bits)
                | 0x7000L                                   // version 7
                | randA;                                    // rand_a (12 bits)
        long lsb = (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) // rand_b (62 bits)
                | 0x8000_0000_0000_0000L;                     // IETF variant
        return new UUID(msb, lsb);
    }
}
