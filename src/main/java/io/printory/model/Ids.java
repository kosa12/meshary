package io.printory.model;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Generates RFC 9562 version 7 UUIDs: a 48-bit millisecond timestamp, a counter that keeps IDs from one process
 * strictly ordered, and random bits. Time-ordered keys append to SQLite's B-tree indexes instead of landing
 * at random positions. The embedded creation time is already exposed as createdAt; access never depends on an ID.
 */
public final class Ids {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static long lastMillis;
    private static int sequence;

    private Ids() {}

    public static UUID next() {
        return next(System.currentTimeMillis());
    }

    static synchronized UUID next(long now) {
        if (now > lastMillis) {
            lastMillis = now;
            sequence = RANDOM.nextInt(1 << 11);
        } else if (++sequence > 0xFFF) {
            // The clock stepped back or one millisecond is exhausted: borrow the next millisecond to stay ordered.
            lastMillis++;
            sequence = RANDOM.nextInt(1 << 11);
        }
        long high = (lastMillis & 0xFFFF_FFFF_FFFFL) << 16 | 0x7000L | sequence;
        long low = 0x8000_0000_0000_0000L | (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL);
        return new UUID(high, low);
    }
}
