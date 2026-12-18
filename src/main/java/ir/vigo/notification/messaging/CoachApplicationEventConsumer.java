package ir.vigo.notification.messaging;

import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import ir.vigo.notification.delivery.AthleteInvitationEmailTemplate;
import ir.vigo.notification.delivery.CoachApplicationEmailTemplate;
import ir.vigo.notification.delivery.EmailContent;
import ir.vigo.notification.delivery.SmtpFailure;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.MessageListener;

import static ir.vigo.notification.messaging.NotificationCommandConsumer.forRecord;

final class CoachApplicationEventConsumer implements MessageListener<byte[], byte[]> {
    private static final Logger log = LoggerFactory.getLogger(CoachApplicationEventConsumer.class);
    private final CoachApplicationEventParser parser = new CoachApplicationEventParser();
    private final AthleteInvitationEventParser invitationParser = new AthleteInvitationEventParser();
    private final CoachApplicationEmailInbox inbox;
    private final AthleteInvitationEmailInbox invitationInbox;
    private final BiConsumer<String, EmailContent> delivery;
    private final String registrationUrl;
    private final Clock clock;

    CoachApplicationEventConsumer(CoachApplicationEmailInbox inbox, AthleteInvitationEmailInbox invitationInbox,
            BiConsumer<String, EmailContent> delivery, String registrationUrl, Clock clock) {
        this.inbox = inbox;
        this.invitationInbox = invitationInbox;
        this.delivery = delivery;
        this.registrationUrl = registrationUrl;
        this.clock = clock;
    }

    @Override
    public void onMessage(ConsumerRecord<byte[], byte[]> record) {
        try {
            var event = UserEventFields.readEvent(record.value());
            var result = parser.parse(record.key(), event);
            if (result != null) {
                var content = CoachApplicationEmailTemplate.render(result.locale(), result.expiresAt(),
                        registrationUrl, result.rejectionReason());
                send(record, result.eventId(), result.email(), content, "Coach application",
                        () -> inbox.claim(result.eventId()), () -> inbox.release(result.eventId()));
                return;
            }

            var invitation = invitationParser.parse(record.key(), event);
            if (invitation == null) {
                return;
            }
            if (!clock.instant().isBefore(invitation.expiresAt())) {
                forRecord(log.atInfo(), record).addKeyValue("event_id", invitation.eventId())
                        .addKeyValue("reason", "EXPIRED").log("Athlete invitation email event expired.");
                return;
            }
            var content = AthleteInvitationEmailTemplate.render(invitation.code(), invitation.expiresAt());
            send(record, invitation.eventId(), invitation.email(), content, "Athlete invitation",
                    () -> invitationInbox.claim(invitation.eventId(), invitation.invitationId(), invitation.generation()),
                    () -> invitationInbox.release(invitation.eventId()));
        } catch (CommandRejected rejected) {
            forRecord(log.atWarn(), record).addKeyValue("reason", rejected.getMessage())
                    .log("User email event rejected.");
        }
    }

    private void send(ConsumerRecord<byte[], byte[]> record, UUID eventId, String email, EmailContent content,
            String kind, BooleanSupplier claim, Runnable release) {
        if (!claim.getAsBoolean()) {
            forRecord(log.atDebug(), record).addKeyValue("event_id", eventId)
                    .log(kind + " email event was already claimed.");
            return;
        }
        try {
            delivery.accept(email, content);
            forRecord(log.atInfo(), record).addKeyValue("event_id", eventId)
                    .log("SMTP relay accepted the " + kind.toLowerCase(Locale.ROOT) + " email.");
        } catch (SmtpFailure failure) {
            forRecord(log.atWarn(), record).addKeyValue("event_id", eventId)
                    .addKeyValue("reason", failure.reason().name()).log(kind + " SMTP delivery failed.");
            if (failure.retryable()) {
                release.run();
                throw failure;
            }
        } catch (RuntimeException ignored) {
            forRecord(log.atError(), record).addKeyValue("event_id", eventId)
                    .log(kind + " email delivery ended with an unknown outcome.");
            // Keep the claim whenever SMTP may have accepted the message.
        }
    }
}
