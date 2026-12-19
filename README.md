# Vigo Notification Service

## IN_APP REST (opt-in)

`NOTIFICATION_IN_APP_ENABLED=true` activates the existing owner-scoped list,
unread-count and mark-read API with service-owned JWT/JWKS authentication.
Required DB/Auth settings validate at startup; Flyway migrates the configured
schema before serving requests. A bounded Hikari pool and PostgreSQL driver are
included. The IN_APP switch controls its JWT settings and HTTP routes.
See [runtime configuration and verification](docs/in-app-runtime.md).

Kafka v2 can ingest durable IN_APP notifications in an isolated synthetic
environment. See the [v2 Kafka runbook](docs/notification-kafka-v2.md) for test
configuration and the requirements for shared Development activation.

## User event emails (coach applications and athlete invitations)

Set `NOTIFICATION_KAFKA_USER_EVENTS_ENABLED=true` with the Kafka broker, SMTP
relay and `NOTIFICATION_DB_*` settings in `.env.example`. Flyway creates the
email inbox tables on startup. The consumer uses `user.events` and defaults to the
`vigo-notification-service-user-events` group. A new group reads from the
configured offset reset policy, which defaults to `earliest`.

Approved and rejected v2 events from `user-service` send Persian or English
email. Approval shows the invitation deadline as Solar Hijri and Gregorian dates
based on Asia/Tehran and includes the regular
registration link (`NOTIFICATION_REGISTRATION_URL`, default
`https://vigoapp.ir/register`). Rejection includes the review reason when
provided in `data.reason`. The reason is kept out of service logs.

`AthleteInvitationRequested` v1 from `user-service` uses that same consumer and
SMTP relay. The Kafka key is the invitation's internal stream UUID
(`aggregate_id`). Its `data` contains a positive numeric `invitation_id` and
`generation`, `email`, a five-character uppercase alphanumeric `code`, and an
ISO-8601 `expires_at` with a time zone. The email uses the same Vigo layout,
in Persian, and displays the code and expiry in Tehran time. Its signup link is
`https://vigoapp.ir/register/invitation?invite_code=<code>` with the event code
as a URL-encoded query parameter. Both the HTML and plain-text alternatives
also explain the manual vigoapp.ir → Get started → Enter coach code route,
followed by email verification and the password step. The HTML has a visible
signup button and a clickable homepage link that do not depend on images.
Expired events
are skipped. The invitation inbox deduplicates by event ID and by
(invitation ID, generation), without storing the code or email address.
The producer must publish the direct fields; encrypted-only payloads are not
supported. No additional environment variables are required.

The service commits the `event_id` claim in PostgreSQL before submitting mail.
It retries confirmed transient SMTP failures up to twice. An uncertain relay
response or a crash after the claim can leave delivery unconfirmed. The claim
prevents a second submission on Kafka redelivery.

## APPROVED FOUNDATION

Independent operational service foundation using Java 21 LTS, Spring Boot 4.1.1,
Maven 3.9.16 and Maven Wrapper tooling 3.3.4 (script-only, matching the API Gateway).
Package root: `ir.vigo.notification`. Canonical repository: `vigo-platform/notification`.

The servlet/MVC HTTP stack serves management endpoints only. Spring Boot manages
the Kafka, WebMVC and Actuator starters and the WebMVC test starter. Structured
JSON logging uses `logstash-logback-encoder` 8.0, matching Auth. The SMTP client
uses Jakarta Mail with the Angus provider.

### Build, test and run

Prerequisite: JDK 21; Unix hosts also need unzip for the checksum-pinned ZIP
distribution. Maven is supplied by the Wrapper. Initial dependency and
Wrapper downloads require network access; default startup and tests require no broker,
database, mail server, credentials or other Vigo services.

Windows PowerShell:

```powershell
.\mvnw.cmd -B -ntp clean verify
Copy-Item .env.example .env
java -jar target/vigo-notification-service.jar
```

Linux/macOS:

```sh
chmod +x mvnw
./mvnw -B -ntp clean verify
cp .env.example .env
java -jar target/vigo-notification-service.jar
```

Set `SERVER_PORT` in the process environment or in the `.env` file in the working
directory. The default is `8080`. Process environment variables take precedence
over file values. Docker accepts the same file through `--env-file`.

### Forwarded headers and logging

Like Auth, the HTTP server uses `forward-headers-strategy: framework`. Behind a
trusted proxy, have it replace client-provided forwarded headers with trusted
values. For direct access, set `SERVER_FORWARD_HEADERS_STRATEGY=none` in the
process environment.

Outside Docker, the console uses Auth's Spring Boot log pattern with structured
key/value fields and the correlation slot. Logback also sends JSON events with
`service_name=notification` to Vector at `LOG_VECTOR_DESTINATION` (`localhost:5044`
by default). Vector forwards them to Elasticsearch. Set `LOG_VECTOR_ENABLED=false`
for a console-only local run. Set `LOG_LEVEL` to adjust the root log level.

The Docker image writes one JSON event per line to stdout using the same Logstash
encoder as Auth. The existing Vector Docker source selects the container by its
`logging=true` label and unpacks the JSON fields before indexing in Elasticsearch.
Leave `LOG_CONSOLE_FORMAT` and `LOG_VECTOR_ENABLED` unset in a shared `.env` to
keep the runtime defaults.

### Management endpoints

- `GET /actuator` lists links to the exposed management endpoints.
- `GET /actuator/health` returns the aggregate status with details and components hidden.
- `GET /actuator/info` returns `{}` with info contributors disabled.
- `GET /actuator/prometheus` returns metrics in Prometheus exposition format.
- JMX is disabled and all Actuator JMX exposure is excluded.

Default endpoint access is denied. Health, info and Prometheus have read-only
HTTP access. IN_APP routes require bearer authentication when enabled. With v1 enabled,
health reports DOWN if the OTP listener stops. This check observes the listener
lifecycle. Relay acceptance and Kafka lag are separate delivery signals.

The test suite starts the production configuration on a random port without a
test profile or infrastructure mocks. It checks startup, endpoint inventory,
health contents, info, sensitive routes, discovery, Prometheus metrics and management mutations.

### Docker

Prerequisite: Docker with Linux containers. The multi-stage Dockerfile packages
the executable JAR with Maven and Java 21, then runs it in a Java 21 JRE image as
UID/GID `10001:10001`. The packaging step skips tests, matching Auth.

```sh
docker build -t vigo-notification-service:local .
docker run -d --name notification-local --env-file .env -p 127.0.0.1:18080:8080 vigo-notification-service:local
docker exec notification-local id
curl --fail http://127.0.0.1:18080/actuator
curl --fail http://127.0.0.1:18080/actuator/health
curl --fail http://127.0.0.1:18080/actuator/info
curl --fail http://127.0.0.1:18080/actuator/prometheus
curl -i http://127.0.0.1:18080/actuator/env
docker stop notification-local
docker rm notification-local
```

The last request should return 404. In Windows PowerShell use `curl.exe` for
these commands. If you change `SERVER_PORT` in `.env`, update the container port
in the Docker port mapping.

The **Docker Build & Push** workflow publishes `logtaha/vigo-notification-service`
on manual dispatch or a pushed `build-and-push` / `build-and-push-<version>` tag.
A supplied version is published alongside `latest`. An empty manual tag or a
plain `build-and-push` tag publishes `sha-<short-sha>`. The workflow uses the
`DOCKERHUB_USERNAME` and `DOCKERHUB_TOKEN` repository secrets.

## Kafka command consumer and email delivery

The service reads `NotificationRequested` v1 commands from `notification.commands`,
validates them, and submits an email through the configured SMTP relay. Auth sends
the OTP and the required command metadata, including the recipient, purpose,
template ID, locale and expiry. Notification inserts the OTP into the selected
template and sends UTF-8 HTML with a plain-text alternative.

The four OTP purposes have distinct subjects and text. The default template
language is Persian with a right-to-left layout. Set the required v1 `data.locale`
to `fa` for Persian or `en` for English. The copy lives in
[`mail/otp.properties`](src/main/resources/mail/otp.properties) and
[`mail/otp_en.properties`](src/main/resources/mail/otp_en.properties). Both use
[`mail/otp.html`](src/main/resources/mail/otp.html) for the email layout. The
Persian layout embeds Vazirmatn under the [SIL Open Font License](src/main/resources/mail/fonts/OFL-Vazirmatn.txt)
and uses system fonts when the mail client omits embedded fonts.

Contract source: [api-contracts PR #1](https://github.com/vigo-platform/api-contracts/pull/1),
head `7e3a792d97863c75df4a338570ccd81161f6b3a4`,
`messaging/notification/notification-requested.v1.schema.json` and its README.
**Do not merge this implementation until the contract PR is approved/merged and
compatibility with the eventual main contract is rechecked.**

The Kafka string key must exactly match `event_id`. Only `auth-service`, `EMAIL`,
the four OTP purposes (login, registration, password change/reset), and `fa`/`en`
are accepted. Purpose/template combinations, six ASCII OTP digits, UUIDs, closed
objects, mailbox syntax/lengths and UTC timestamps are validated without coercion.
Duplicate JSON properties and trailing JSON are rejected. Fractions beyond Java's
nanosecond precision are truncated conservatively, never extending expiry.
`now >= expires_at` is rejected before opening a connection and again after the
SMTP handshake, immediately before submission to the relay.

### Runtime configuration

- `NOTIFICATION_KAFKA_ENABLED=false` is the safe default. No listener is registered
  and no broker is needed for the management-only operational foundation.
- When `NOTIFICATION_KAFKA_ENABLED=true`, set `KAFKA_BOOTSTRAP_SERVERS` and the
  SMTP relay settings before startup. A missing broker address or invalid SMTP
  configuration fails startup. The first valid command opens the SMTP connection.
- `KAFKA_CONSUMER_GROUP` defaults to `vigo-notification-service-v1`, a stable,
  non-secret application subscriber identity. Replicas share it; changing it creates
  a separate subscription and may replay commands. Isolate environments at the
  broker/group level. Values are supplied at runtime without rebuilding.
- Provision `notification.commands` externally; topic auto-creation is disabled.
- The explicitly configured offset reset is `earliest` for a group without offsets.
  Existing group offsets take precedence; historical expired commands are rejected.

### External SMTP relay

Set these values in the local `.env` or in the process environment. Docker can
load them with `--env-file .env`.

| Setting | Value |
| --- | --- |
| `SMTP_HOST`, `SMTP_PORT` | Relay hostname and port. The example uses `465` with `TLS`. |
| `SMTP_SECURITY` | `STARTTLS` requires a TLS upgrade, normally on port `587`. `TLS` connects over TLS immediately, normally on port `465`. `NONE` supports a trusted plaintext relay with authentication disabled. |
| `SMTP_AUTH` | Defaults to `true`. Set to `false` for a relay that accepts submissions without credentials. |
| `SMTP_USERNAME`, `SMTP_PASSWORD` | Relay credentials, required when `SMTP_AUTH=true`. |
| `SMTP_FROM_ADDRESS`, `SMTP_FROM_NAME` | Sender mailbox authorized by the relay and its display name. The example display name is `Vigo`. |
| `SMTP_CONNECT_TIMEOUT_MS`, `SMTP_READ_TIMEOUT_MS`, `SMTP_WRITE_TIMEOUT_MS` | Positive timeouts in milliseconds. Each defaults to `5000`. |

TLS validates the relay certificate against the JVM trust store and verifies its
hostname. The service records success when the relay accepts the message. The relay
handles onward delivery to the mailbox.

### Acknowledgment, failures and privacy

V1 polls one command at a time and uses record acknowledgments with auto-commit
disabled. It checks expiry on every delivery attempt and again after SMTP connects.
Invalid and expired commands are acknowledged and skipped.

A connection failure or an explicit temporary SMTP rejection (4xx during submission)
gets up to two retries with a one-second backoff. Unexpected processing exceptions
use the same limit. If all three attempts fail, the consumer logs
`notification_command_exhausted` with partition and offset, acknowledges the record
and continues. A permanent submission rejection (5xx), failed authentication, or
unconfirmed submission (for example a lost final DATA reply) ends that command
immediately. A new OTP request can be processed as soon as the relay is available.
Terminal failures have no automatic redelivery or dead-letter copy of the OTP.

Monitor `notification_command_failed` for the fixed failure reason and
`notification_command_exhausted` for the last unsuccessful retry. Errors outside
record processing leave offsets alone. Poll errors back off before another poll,
and Kafka authentication/authorization failures retry at ten-second intervals.
A running listener can still be waiting for the broker or relay.

For v1, match `partition` and `offset` across command events on
`notification.commands`. A retry event gives the failed and next attempt numbers
and the backoff in milliseconds. Attempt numbering is local to the current retry
cycle and may start again after a restart or reassignment. A later
`notification_command_accepted` for the same record confirms relay acceptance.
An `EXPIRED` rejection during retry ends the command.
`notification_consumer_started` marks listener startup.
`notification_consumer_stopped` includes the Kafka lifecycle reason, including
`NORMAL` on an orderly shutdown.

For the Docker JSON console, follow the last 30 minutes and new events with:

```sh
docker compose logs --since 30m -f --no-color --no-log-prefix notification |
  jq -Rc --unbuffered 'fromjson? | select((.event // "") | startswith("notification_")) | {time: .["@timestamp"], event, partition, offset, outcome, reason, failed_attempt, next_attempt, backoff_ms} | with_entries(select(.value != null))'
```

Command logs use fixed event, outcome and reason fields. Payloads, keys, headers,
OTP, destination, template parameters and original exceptions are never logged by
the adapter; the command model's `toString()` is redacted. Keep Kafka/framework
payload-level DEBUG/TRACE logging disabled in operation.

At-least-once consumption permits duplicates. Logical identity is `(producer,
event_id)`; no in-memory guard is used because it would give misleading reliability
across restarts/replicas. Durable duplicate suppression is deferred. There is no
exactly-once email guarantee, cancellation, supersession or per-recipient ordering.

### Tests and scope

Fast tests exercise validation, all purposes/locales, expiry, boundary invocation,
duplicates, privacy and enabled/disabled wiring without an external or embedded
Kafka broker. Existing management endpoint checks remain applicable.

No database/JPA, Redis, notification history/read-unread,
In-App, WebSocket/SSE, REST business endpoints, JWT/security, durable retry, DLQ,
service discovery, credentials, Auth producer changes or Gateway changes are included.
The Kafka starter transitively brings Boot transaction/persistence infrastructure
and `spring-tx`; this does not configure a database or implement persistence.
