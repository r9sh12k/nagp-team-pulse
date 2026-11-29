package com.teampulse.events.codec;

import com.teampulse.events.EventEnvelope;
import com.teampulse.events.TrackingEvents.ActivityCompleted;
import com.teampulse.events.TrackingEvents.HabitTarget;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EventCodecTest {

    private final EventCodec codec = new EventCodec(EventCodec.defaultMapper());

    @Test
    void roundTripsAnEnvelopeThroughTheEventBridgeShape() {
        ActivityCompleted payload = new ActivityCompleted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                null, "STEPS", false, new BigDecimal("8200"), "STEPS", LocalDate.of(2026, 11, 25),
                "Asia/Kolkata", "/o/b/a/p", new HabitTarget(new BigDecimal("8000"), "DAILY"));
        EventEnvelope<ActivityCompleted> envelope = new EventEnvelope<>(UUID.randomUUID(), payload.eventName(), 1,
                Instant.parse("2026-11-25T08:15:30Z"), UUID.randomUUID(), "event-tracking-service@test", null, payload);

        InboundEvent decoded = codec.decodeEventBridgeMessage(codec.eventBridgeMessage("teampulse.tracking", envelope));

        assertThat(decoded.detailType()).isEqualTo("ActivityCompleted.v1");
        assertThat(decoded.source()).isEqualTo("teampulse.tracking");
        assertThat(decoded.envelope().eventId()).isEqualTo(envelope.eventId());
        assertThat(codec.payload(decoded, ActivityCompleted.class)).isEqualTo(payload);
    }

    @Test
    void toleratesUnknownFieldsForAdditiveSchemaChanges() {
        String body = """
                {"detail-type":"EmployeeOffboarded.v1","source":"teampulse.identity","account":"123",
                 "detail":{"eventId":"0193b1c2-8d4e-7f10-a2b3-c4d5e6f70809","type":"EmployeeOffboarded","version":1,
                           "occurredAt":"2026-11-25T08:15:30Z","orgId":"0193a3b2-1111-7000-8000-000000000001",
                           "newTopLevelField":true,
                           "data":{"employeeId":"0193a3b2-6f1e-7c2a-9d55-2b8c1f0e9a11","addedLater":"x"}}}""";

        InboundEvent decoded = codec.decodeEventBridgeMessage(body);

        assertThat(codec.payload(decoded, com.teampulse.events.IdentityEvents.EmployeeOffboarded.class).employeeId())
                .isEqualTo(UUID.fromString("0193a3b2-6f1e-7c2a-9d55-2b8c1f0e9a11"));
    }

    @Test
    void derivesADeterministicIdForSchedulerTicks() {
        String tick = """
                {"detail-type":"ReminderTick.v1","source":"teampulse.scheduler",
                 "detail":{"eventId":"exec-42","type":"ReminderTick","version":1,"occurredAt":"2026-11-25T08:15:00Z",
                           "data":{"scheduledTime":"2026-11-25T08:15:00Z"}}}""";

        UUID first = codec.decodeEventBridgeMessage(tick).envelope().eventId();
        UUID second = codec.decodeEventBridgeMessage(tick).envelope().eventId();

        assertThat(first).isEqualTo(second);
    }

    @Test
    void rejectsMalformedMessages() {
        assertThatThrownBy(() -> codec.decodeEventBridgeMessage("not json"))
                .isInstanceOf(MalformedEventException.class);
        assertThatThrownBy(() -> codec.decodeEventBridgeMessage("{\"detail-type\":\"X.v1\",\"detail\":{}}"))
                .isInstanceOf(MalformedEventException.class)
                .hasMessageContaining("eventId");
    }
}
