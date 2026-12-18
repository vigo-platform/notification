package ir.vigo.notification.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import static ir.vigo.notification.messaging.UserEventFields.*;

final class AthleteInvitationEventParser {
    Result parse(byte[] key, JsonNode event) {
        var version = event.path("event_version");
        if (!"AthleteInvitationRequested".equals(event.path("event_type").asString(""))
                || !"user-service".equals(event.path("producer").asString(""))
                || !version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1) {
            return null;
        }

        UUID eventId = uuid(text(event, "event_id"));
        // The Kafka key is the invitation's internal stream UUID, not its numeric ID.
        String aggregateId = text(event, "aggregate_id");
        uuid(aggregateId);
        if (!Arrays.equals(key, aggregateId.getBytes(StandardCharsets.US_ASCII))) {
            throw new CommandRejected("KEY_MISMATCH");
        }
        JsonNode data = event.path("data");
        long invitationId = positiveLong(data, "invitation_id");
        long generation = positiveLong(data, "generation");
        String email = text(data, "email");
        validateMailbox(email);
        String code = text(data, "code");
        if (!code.matches("[A-Z0-9]{5}")) {
            throw new CommandRejected("INVITATION_CODE_FORMAT");
        }
        Instant expiresAt = deadline(text(data, "expires_at"));
        return new Result(eventId, invitationId, generation, email, code, expiresAt);
    }

    private static long positiveLong(JsonNode data, String field) {
        JsonNode value = data.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
            throw new CommandRejected("FIELD_TYPE");
        }
        return value.longValue();
    }

    record Result(UUID eventId, long invitationId, long generation, String email, String code, Instant expiresAt) {
        @Override
        public String toString() {
            return "AthleteInvitationResult[redacted]";
        }
    }
}
