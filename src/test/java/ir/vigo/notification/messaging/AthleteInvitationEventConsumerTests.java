package ir.vigo.notification.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import ir.vigo.notification.delivery.EmailContent;
import ir.vigo.notification.delivery.SmtpFailure;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.common.TopicPartition;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.mock.MockConsumerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class AthleteInvitationEventConsumerTests {
    private static final String STREAM = "c874fda7-4713-4614-b3fa-fb4b12ff0af4";
    private static final String CODE = "0AB9Z";
    private static final String EMAIL = "athlete@example.invalid";
    private static final String EXPIRES = "2026-12-20T12:00:00Z";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
    private static final String EVENT = """
            {
              "event_id": "6b320ea9-ad81-4a7f-9593-cf1a50feddec",
              "event_type": "AthleteInvitationRequested",
              "event_version": 1,
              "producer": "user-service",
              "aggregate_id": "%s",
              "aggregate_version": 1,
              "data": {
                "invitation_id": 42,
                "generation": 1,
                "email": "%s",
                "code": "%s",
                "expires_at": "%s"
              }
            }
            """.formatted(STREAM, EMAIL, CODE, EXPIRES);
    private JdbcDataSource database;

    @BeforeEach
    void createInbox() throws Exception {
        database = new JdbcDataSource();
        database.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (var connection = database.getConnection(); var statement = connection.createStatement()) {
            for (String migration : List.of("V3__create_coach_application_email_inbox.sql",
                    "V4__create_athlete_invitation_email_inbox.sql")) {
                statement.execute(new ClassPathResource("inapp/postgresql/" + migration)
                        .getContentAsString(StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void sendsBrandedPersianInvitationAndDeduplicatesAcrossConsumerInstances(CapturedOutput output) {
        List<EmailContent> sent = new ArrayList<>();
        BiConsumer<String, EmailContent> relay = (recipient, content) -> {
            assertThat(recipient).isEqualTo(EMAIL);
            sent.add(content);
        };

        consumer(relay).onMessage(record(STREAM, EVENT));
        consumer(relay).onMessage(record(STREAM, EVENT));
        // A duplicate business event may carry a different event UUID.
        consumer(relay).onMessage(record(STREAM, anotherEventId(EVENT)));
        // A resend has its own generation and code.
        consumer(relay).onMessage(record(STREAM, anotherEventId(EVENT)
                .replace("\"generation\": 1", "\"generation\": 2")
                .replace("\"aggregate_version\": 1", "\"aggregate_version\": 2")
                .replace(CODE, "9ZYX0")));

        assertThat(sent).satisfiesExactly(first -> {
            assertThat(first.language()).isEqualTo("fa");
            assertThat(first.subject()).contains("دعوت‌نامه");
            String invitationUrl = "https://vigoapp.ir/register/invitation?invite_code=" + CODE;
            assertThat(first.text()).contains("کد دعوت\n" + CODE, "۲۹ آذر ۱۴۰۵، ۱۵:۳۰", "تیم ویگو",
                    "پذیرش دعوت و ثبت‌نام", invitationUrl);
            assertThat(first.text()).containsSubsequence("مسیر جایگزین از طریق سایت",
                    "۱. به وب‌سایت https://vigoapp.ir بروید.", "۲. روی «شروع کنید» کلیک کنید.",
                    "۳. گزینهٔ «وارد کردن کد مربی» را انتخاب کنید.", "تکمیل پذیرش دعوت",
                    "کد تأیید ارسال‌شده به ایمیل‌تان", "رمز عبور حساب جدید", "رمز عبور حساب فعلی");
            assertThat(first.html()).contains("dir=\"rtl\"", "dir=\"ltr\"", CODE,
                    "۲۹ آذر ۱۴۰۵، ۱۵:۳۰", "cid:vigo-logo", "Vazirmatn", "#172f2a",
                    "href=\"" + invitationUrl + "\"", "پذیرش دعوت و ثبت‌نام");
            assertThat(first.html()).containsSubsequence("href=\"" + invitationUrl + "\"",
                    "پذیرش دعوت و ثبت‌نام", "مسیر جایگزین از طریق سایت", "href=\"https://vigoapp.ir\"",
                    "روی «شروع کنید» کلیک کنید.", "گزینهٔ «وارد کردن کد مربی» را انتخاب کنید.",
                    "تکمیل پذیرش دعوت", "کد تأیید ارسال‌شده به ایمیل‌تان", "رمز عبور حساب جدید", "رمز عبور حساب فعلی");
            assertThat(first.inlineImage().resource().exists()).isTrue();
        }, resend -> {
            String invitationUrl = "https://vigoapp.ir/register/invitation?invite_code=9ZYX0";
            assertThat(resend.text()).contains("9ZYX0", invitationUrl).doesNotContain(CODE);
            assertThat(resend.html()).contains("href=\"" + invitationUrl + "\"").doesNotContain("?invite_code=" + CODE);
        });
        assertThat(output.getAll()).doesNotContain(EMAIL, CODE, "9ZYX0");
    }

    @Test
    void rejectsMalformedFieldsWithoutExposingEmailOrCode(CapturedOutput output) {
        var consumer = consumer((recipient, content) -> { throw new AssertionError("Unexpected delivery"); });
        for (String invalid : List.of(
                EVENT.replace("\"invitation_id\": 42", "\"invitation_id\": 0"),
                EVENT.replace("\"generation\": 1", "\"generation\": 1.5"),
                EVENT.replace("\"generation\": 1", "\"generation\": 9223372036854775808"),
                EVENT.replace(EMAIL, "invalid@example.invalid,other@example.invalid"),
                EVENT.replace(CODE, "abc12"),
                EVENT.replace(CODE, "AB12"),
                EVENT.replace(EXPIRES, "2026-12-20"),
                EVENT.replace("\"code\": \"" + CODE + "\"", "\"ciphertext\": \"encrypted-only\""),
                EVENT.replace("\"code\": \"" + CODE + "\"", "\"code\": \"" + CODE + "\", \"code\": \"ZZZZZ\""),
                EVENT + " confidential-trailing-input")) {
            consumer.onMessage(record(STREAM, invalid));
        }
        consumer.onMessage(record("42", EVENT));
        consumer.onMessage(record(STREAM, EVENT.replace("user-service", "other-service")));
        consumer.onMessage(record(STREAM, EVENT.replace("\"event_version\": 1", "\"event_version\": 2")));
        consumer.onMessage(record(STREAM, EVENT.replace("AthleteInvitationRequested", "AthleteInvitationAccepted")));

        assertThat(output.getAll()).contains("FIELD_TYPE", "DESTINATION", "INVITATION_CODE_FORMAT",
                "INVITATION_DEADLINE", "KEY_MISMATCH", "MALFORMED_JSON")
                .doesNotContain(EMAIL, CODE, "encrypted-only", "confidential-trailing-input");
    }

    @Test
    void skipsExpiredInvitationsIncludingExactDeadline(CapturedOutput output) {
        var consumer = consumer((recipient, content) -> { throw new AssertionError("Unexpected delivery"); });
        consumer.onMessage(record(STREAM, EVENT.replace(EXPIRES, CLOCK.instant().toString())));
        consumer.onMessage(record(STREAM, EVENT.replace(EXPIRES, CLOCK.instant().minusSeconds(1).toString())));
        assertThat(output.getAll()).contains("EXPIRED").doesNotContain(EMAIL, CODE);
    }

    @ParameterizedTest
    @EnumSource(value = SmtpFailure.Reason.class, names = {"CONNECTION_FAILED", "TEMPORARY_REJECTION"})
    void releasesClaimForRetryableSmtpFailures(SmtpFailure.Reason reason) {
        var attempts = new AtomicInteger();
        var consumer = consumer((recipient, content) -> {
            if (attempts.incrementAndGet() == 1) throw new SmtpFailure(reason);
        });
        var message = record(STREAM, EVENT);
        assertThatThrownBy(() -> consumer.onMessage(message)).isInstanceOf(SmtpFailure.class);
        consumer.onMessage(message);
        consumer.onMessage(message);
        assertThat(attempts).hasValue(2);
    }

    @ParameterizedTest
    @EnumSource(value = SmtpFailure.Reason.class, names = {"AUTH_FAILED", "PERMANENT_REJECTION", "ACCEPTANCE_UNKNOWN"})
    void keepsClaimForNonRetryableSmtpFailures(SmtpFailure.Reason reason) {
        var attempts = new AtomicInteger();
        var consumer = consumer((recipient, content) -> {
            attempts.incrementAndGet();
            throw new SmtpFailure(reason);
        });
        consumer.onMessage(record(STREAM, EVENT));
        consumer.onMessage(record(STREAM, anotherEventId(EVENT)));
        assertThat(attempts).hasValue(1);
    }

    @Test
    void keepsClaimForUnknownRuntimeOutcomeWithoutLoggingMessage(CapturedOutput output) {
        var attempts = new AtomicInteger();
        var consumer = consumer((recipient, content) -> {
            attempts.incrementAndGet();
            throw new IllegalStateException(EMAIL + " " + CODE);
        });
        consumer.onMessage(record(STREAM, EVENT));
        consumer.onMessage(record(STREAM, EVENT));
        assertThat(attempts).hasValue(1);
        assertThat(output.getAll()).doesNotContain(EMAIL, CODE);
    }

    @Test
    void concurrentDuplicateGenerationsAreSubmittedOnce() throws Exception {
        var attempts = new AtomicInteger();
        BiConsumer<String, EmailContent> relay = (recipient, content) -> attempts.incrementAndGet();
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = tasks.submit(() -> consumer(relay).onMessage(record(STREAM, EVENT)));
            var duplicate = tasks.submit(() -> consumer(relay).onMessage(record(STREAM, anotherEventId(EVENT))));
            first.get();
            duplicate.get();
        }
        assertThat(attempts).hasValue(1);
    }

    @Test
    void existingKafkaErrorHandlerRetriesTwiceAndContinues(CapturedOutput output) {
        var partition = new TopicPartition("user.events", 0);
        var kafka = new MockConsumer<byte[], byte[]>("earliest");
        var attempts = new CopyOnWriteArrayList<String>();
        var listener = consumer((recipient, content) -> {
            boolean firstInvitation = content.text().contains(CODE);
            attempts.add(firstInvitation ? "first" : "second");
            if (firstInvitation) throw new SmtpFailure(SmtpFailure.Reason.TEMPORARY_REJECTION);
        });
        kafka.schedulePollTask(() -> {
            kafka.updateBeginningOffsets(Map.of(partition, 0L));
            kafka.rebalance(List.of(partition));
            kafka.addRecord(record(STREAM, EVENT));
            var secondBody = anotherEventId(EVENT).replace("\"generation\": 1", "\"generation\": 2")
                    .replace("\"aggregate_version\": 1", "\"aggregate_version\": 2").replace(CODE, "9ZYX0");
            kafka.addRecord(new ConsumerRecord<>(partition.topic(), 0, 1, STREAM.getBytes(StandardCharsets.UTF_8),
                    secondBody.getBytes(StandardCharsets.UTF_8)));
        });
        var properties = new ContainerProperties("user.events");
        properties.setGroupId("user-events-test");
        properties.setAckMode(ContainerProperties.AckMode.RECORD);
        properties.setSyncCommits(true);
        properties.setMessageListener(listener);
        var container = new KafkaMessageListenerContainer<>(new MockConsumerFactory<>(() -> kafka), properties);
        container.setCommonErrorHandler(CoachApplicationKafkaConfiguration.errorHandler());
        container.start();
        try {
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                var committed = kafka.committed(Set.of(partition)).get(partition);
                assertThat(committed).isNotNull();
                assertThat(committed.offset()).isEqualTo(2);
            });
            assertThat(attempts).containsExactly("first", "first", "first", "second");
            assertThat(output.getAll()).contains("User email delivery attempts exhausted")
                    .doesNotContain(EMAIL, CODE, "9ZYX0");
        } finally {
            container.stop();
        }
    }

    private CoachApplicationEventConsumer consumer(BiConsumer<String, EmailContent> relay) {
        return new CoachApplicationEventConsumer(new CoachApplicationEmailInbox(database),
                new AthleteInvitationEmailInbox(database), relay, "https://vigoapp.ir/register", CLOCK);
    }

    private static String anotherEventId(String body) {
        return body.replace("6b320ea9-ad81-4a7f-9593-cf1a50feddec", UUID.randomUUID().toString());
    }

    private static ConsumerRecord<byte[], byte[]> record(String key, String body) {
        return new ConsumerRecord<>("user.events", 0, 0,
                key.getBytes(StandardCharsets.UTF_8), body.getBytes(StandardCharsets.UTF_8));
    }
}
