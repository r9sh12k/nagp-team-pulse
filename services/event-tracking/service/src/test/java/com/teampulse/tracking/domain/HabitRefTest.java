package com.teampulse.tracking.domain;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** P3.1: duplicates and older versions never change the projection. */
class HabitRefTest {

    private final UUID habitId = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();

    @Test
    void appliesNewerSnapshotsOnly() {
        HabitRef ref = HabitRef.from(snapshot(1, "8000", "ACTIVE"));

        assertThat(ref.apply(snapshot(1, "9000", "ACTIVE"))).as("duplicate").isFalse();
        assertThat(ref.apply(snapshot(0, "1000", "ACTIVE"))).as("stale").isFalse();
        assertThat(ref.getTargetValue()).isEqualByComparingTo("8000");

        assertThat(ref.apply(snapshot(2, "10000", "PAUSED"))).isTrue();
        assertThat(ref.getTargetValue()).isEqualByComparingTo("10000");
        assertThat(ref.isActive()).isFalse();
    }

    private HabitSnapshot snapshot(long version, String target, String status) {
        return new HabitSnapshot(habitId, owner, "STEPS", "STEPS", new BigDecimal(target), "DAILY", null,
                "Asia/Kolkata", status, version);
    }
}
