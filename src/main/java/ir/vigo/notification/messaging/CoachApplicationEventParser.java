package ir.vigo.notification.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import static ir.vigo.notification.messaging.UserEventFields.*;

final class CoachApplicationEventParser {
    Result parse(byte[] key, JsonNode event) {
        String type = event.path("event_type").asString("");
        boolean approved = "CoachApplicationApproved".equals(type);
        var version = event.path("event_version");
        if ((!approved && !"CoachApplicationRejected".equals(type))
                || !"user-service".equals(event.path("producer").asString(""))
                || !version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 2) {
            return null;
        }

        UUID eventId = uuid(text(event, "event_id"));
        String applicationId = text(event, "aggregate_id");
        uuid(applicationId);
        JsonNode data = event.path("data");
        if (!applicationId.equals(text(data, "application_id"))
                || !Arrays.equals(key, applicationId.getBytes(StandardCharsets.US_ASCII))) {
            throw new CommandRejected("KEY_MISMATCH");
        }
        if (!(approved ? "APPROVED" : "REJECTED").equals(text(data, "status"))) {
            throw new CommandRejected("STATUS_MISMATCH");
        }
        String locale = text(data, "locale");
        if (!"fa".equals(locale) && !"en".equals(locale)) {
            throw new CommandRejected("LOCALE");
        }
        String email = text(data, "email");
        validateMailbox(email);
        Instant expiresAt = approved ? deadline(text(data, "invitation_expires_at")) : null;
        var reason = data.path("reason");
        String rejectionReason = !approved && reason.isString() ? reason.stringValue().strip() : "";
        return new Result(eventId, email, locale, expiresAt, rejectionReason);
    }

    record Result(UUID eventId, String email, String locale, Instant expiresAt, String rejectionReason) {
        @Override
        public String toString() {
            return "CoachApplicationResult[redacted]";
        }
    }
}
