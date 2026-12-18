package ir.vigo.notification.messaging;

import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;

final class AthleteInvitationEmailInbox {
    private final DataSource dataSource;

    AthleteInvitationEmailInbox(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    boolean claim(UUID eventId, long invitationId, long generation) {
        // Commit before SMTP, just like the coach application email inbox.
        try (var connection = dataSource.getConnection(); var statement = connection.prepareStatement("""
                INSERT INTO athlete_invitation_email (event_id, invitation_id, generation)
                VALUES (?, ?, ?) ON CONFLICT DO NOTHING
                """)) {
            statement.setObject(1, eventId);
            statement.setLong(2, invitationId);
            statement.setLong(3, generation);
            return statement.executeUpdate() == 1;
        } catch (SQLException ignored) {
            throw new IllegalStateException("Athlete invitation email inbox unavailable");
        }
    }

    void release(UUID eventId) {
        try (var connection = dataSource.getConnection(); var statement = connection.prepareStatement(
                "DELETE FROM athlete_invitation_email WHERE event_id = ?")) {
            statement.setObject(1, eventId);
            statement.executeUpdate();
        } catch (SQLException ignored) {
            throw new IllegalStateException("Athlete invitation email inbox unavailable");
        }
    }
}
