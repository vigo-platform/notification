package ir.vigo.notification.messaging;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class UserEventFields {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private UserEventFields() {}

    static JsonNode readEvent(byte[] payload) {
        if (payload == null) {
            throw new CommandRejected("MALFORMED_JSON");
        }
        try {
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)).toString();
            JsonNode event = JSON.readTree(json);
            if (event == null || !event.isObject()) {
                throw new CommandRejected("MALFORMED_JSON");
            }
            return event;
        } catch (CharacterCodingException | JacksonException ignored) {
            throw new CommandRejected("MALFORMED_JSON");
        }
    }

    static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isString()) {
            throw new CommandRejected("FIELD_TYPE");
        }
        return value.stringValue();
    }

    static UUID uuid(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Do not retain untrusted input or exception messages.
        }
        throw new CommandRejected("UUID_FORMAT");
    }

    static void validateMailbox(String value) {
        if (value.length() <= 254 && value.chars().noneMatch(Character::isISOControl)) {
            try {
                var address = new InternetAddress(value, true);
                address.validate();
                if (!address.isGroup() && value.equals(address.getAddress())) {
                    return;
                }
            } catch (AddressException ignored) {
                // AddressException contains the input address.
            }
        }
        throw new CommandRejected("DESTINATION");
    }

    static Instant deadline(String value) {
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            throw new CommandRejected("INVITATION_DEADLINE");
        }
    }
}
