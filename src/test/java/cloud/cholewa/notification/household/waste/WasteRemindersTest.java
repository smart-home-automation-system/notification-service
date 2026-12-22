package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteCollection;
import cloud.cholewa.home.model.WasteFraction;
import cloud.cholewa.notification.household.MemberMessenger;
import cloud.cholewa.notification.household.MemberMessenger.Delivery;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient.Member;
import cloud.cholewa.notification.household.waste.WasteReminder.Kind;
import cloud.cholewa.notification.household.waste.WasteReminders.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//The pass of the waste collection reminders (HAS-626): each reminder once - marked after at least one recipient took
//it, never told again while only its marking fails -, one nobody took tried again, and one pass at a time
@ExtendWith(OutputCaptureExtension.class)
class WasteRemindersTest {

    private static final ZoneId HOUSE = ZoneId.of("Europe/Warsaw");
    private static final Member BORYS = new Member("Borys", "+48500000002", true, "resident");
    private static final Member LIWIA = new Member("Liwia", "+48500000001", true, "resident");
    private static final Member EWA = new Member("Ewa", "+48500000003", false, "resident");
    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 11);
    //in UTC, as the pod runs: 09:00 of the house on the Saturday and 19:00 on the Sunday
    private static final Instant SATURDAY_MORNING = Instant.parse("2027-01-09T08:00:00Z");
    private static final Instant SUNDAY_EVENING = Instant.parse("2027-01-10T18:00:00Z");

    private final WasteCollectionsClient collections = mock(WasteCollectionsClient.class);
    private final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
    private final MemberMessenger messenger = mock(MemberMessenger.class);
    private final AtomicReference<Instant> now = new AtomicReference<>(SATURDAY_MORNING);
    private WasteReminders sut;

    private static WasteCollection regular() {
        return new WasteCollection().date(MONDAY).fractions(List.of(WasteFraction.MIXED));
    }

    @BeforeEach
    void setUp() {
        when(registry.members()).thenReturn(Mono.just(List.of(LIWIA, BORYS, EWA)));
        when(collections.recipients()).thenReturn(Mono.just(List.of("Borys", "liwia")));
        when(collections.collections(any(), any())).thenReturn(Mono.just(List.of(regular())));
        when(collections.markReminded(any())).thenReturn(Mono.empty());
        when(messenger.deliver(any(), any())).thenReturn(Mono.just(Delivery.PUSH));
        when(messenger.deliverByBoth(any(), any())).thenReturn(Mono.just(Delivery.PUSH_AND_SMS));
        final Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(call -> now.get());
        when(clock.getZone()).thenReturn(HOUSE);
        sut = new WasteReminders(collections, registry, messenger, new WasteProperties(true, Duration.ofMinutes(5),
            LocalTime.of(9, 0), LocalTime.of(20, 0), LocalTime.of(19, 0), LocalTime.of(22, 0), "0 0 9 1,15 12 *", HOUSE),
            clock);
    }

    private void expect(final Outcome outcome) {
        sut.run().as(StepVerifier::create).expectNext(outcome).verifyComplete();
    }

    private static WasteReminder reminder(final Kind kind) {
        return argThat(reminder -> reminder != null && reminder.kind() == kind && reminder.date().equals(MONDAY));
    }

    //today to today + 14 days - the end of the range of database-service is not included
    @Test
    void should_remind_every_recipient_in_advance_and_mark_the_day_once() {
        expect(new Outcome(2, 1));

        verify(collections).collections(LocalDate.of(2027, 1, 9), LocalDate.of(2027, 1, 24));
        verify(messenger).deliver(eq(BORYS), argThat(message -> message.sms().startsWith("W poniedziałek (11.01)")));
        verify(messenger).deliver(eq(LIWIA), any());
        verify(messenger, never()).deliverByBoth(any(), any());
        verify(collections).markReminded(reminder(Kind.ADVANCE));
    }

    //"now" is read by every pass, not frozen at the first
    @Test
    void should_remind_by_a_push_and_an_sms_in_the_evening_as_the_clock_moves_on() {
        final Mono<Outcome> pass = sut.run();
        now.set(Instant.parse("2027-01-10T17:59:00Z"));
        pass.as(StepVerifier::create).expectNext(Outcome.NOTHING).verifyComplete();
        now.set(SUNDAY_EVENING);
        pass.as(StepVerifier::create).expectNext(new Outcome(2, 1)).verifyComplete();

        verify(messenger).deliverByBoth(eq(LIWIA), argThat(message -> message.sms().startsWith("Jutro") && message.sticky()));
        verify(messenger, never()).deliver(any(), any());
        verify(collections).markReminded(reminder(Kind.EVENING));
    }

    @Test
    void should_remind_of_a_special_day_by_both_in_advance() {
        when(collections.collections(any(), any())).thenReturn(Mono.just(List.of(
            new WasteCollection().date(LocalDate.of(2027, 1, 16)).fractions(List.of(WasteFraction.BULKY)))));

        expect(new Outcome(2, 1));
        verify(messenger, times(2)).deliverByBoth(any(), any());
    }

    //a confirmed day, a marked one, or nothing due: nobody is asked for
    @Test
    void should_send_nothing_for_a_confirmed_or_a_marked_day() {
        now.set(SUNDAY_EVENING);
        when(collections.collections(any(), any())).thenReturn(
            Mono.just(List.of(regular().putOutAt(LocalDateTime.of(2027, 1, 10, 17, 30)).putOutBy("Liwia"))),
            Mono.just(List.of(regular().eveningRemindedAt(LocalDateTime.of(2027, 1, 10, 19, 2)))),
            Mono.just(List.of()));

        expect(Outcome.NOTHING);
        expect(Outcome.NOTHING);
        expect(Outcome.NOTHING);
        verifyNoInteractions(messenger, registry);
        verify(collections, never()).recipients();
        verify(collections, never()).markReminded(any());
    }

    //one took it: marked, the failed one is an ERROR and not retried
    @Test
    void should_mark_a_reminder_one_recipient_took_and_never_retry_the_other(final CapturedOutput output) {
        when(messenger.deliver(eq(BORYS), any())).thenReturn(Mono.just(Delivery.FAILED));

        expect(new Outcome(1, 1));

        verify(collections).markReminded(any());
        assertThat(output).contains("The advance waste reminder of 2027-01-11 was not delivered to [Borys]")
            .doesNotContain("+48500000002").doesNotContain("odbiór");
    }

    //nobody took it - failed, unreachable or broken: not marked, tried again by the next pass
    @Test
    void should_try_again_a_reminder_nobody_took() {
        when(messenger.deliver(eq(BORYS), any())).thenReturn(Mono.error(new IllegalStateException("broken")),
            Mono.just(Delivery.PUSH));
        when(messenger.deliver(eq(LIWIA), any())).thenReturn(Mono.just(Delivery.UNREACHABLE));

        expect(Outcome.NOTHING);
        verify(collections, never()).markReminded(any());
        expect(new Outcome(1, 1));
    }

    //database-service answers the reads and refuses the mark: nobody is told a second time, only the mark is repeated
    @Test
    void should_repeat_the_marking_alone_when_it_failed(final CapturedOutput output) {
        when(collections.markReminded(any())).thenReturn(Mono.error(new IllegalStateException("answered 500")),
            Mono.error(new IllegalStateException("answered 500")), Mono.empty());

        expect(new Outcome(2, 0));
        expect(Outcome.NOTHING);
        expect(new Outcome(0, 1));

        verify(messenger, times(2)).deliver(any(), any());
        verify(collections, times(3)).markReminded(any());
        assertThat(output).contains("The advance waste reminder of 2027-01-11 went and is not marked");
    }

    //a pass cut off by its bound while one recipient still hangs: the one told is not told again
    @Test
    void should_only_mark_after_a_pass_cut_off_between_a_delivery_and_the_marking() {
        when(messenger.deliver(eq(LIWIA), any())).thenReturn(Mono.never());

        sut.run().as(StepVerifier::create).thenAwait(Duration.ofMillis(50)).thenCancel().verify();
        verify(collections, never()).markReminded(any());

        expect(new Outcome(0, 1));
        verify(messenger).deliver(eq(BORYS), any());
    }

    @Test
    void should_skip_a_recipient_switched_off_or_unknown_with_a_warning(final CapturedOutput output) {
        when(collections.recipients()).thenReturn(Mono.just(List.of("Ewa", "Nobody", "Borys")));

        expect(new Outcome(1, 1));

        verify(messenger, never()).deliver(eq(EWA), any());
        assertThat(output).contains("[Ewa] gets no waste collection reminder").contains("[Nobody] gets no waste");
    }

    @Test
    void should_warn_and_mark_nothing_without_recipients(final CapturedOutput output) {
        when(collections.recipients()).thenReturn(Mono.just(List.of()));

        expect(Outcome.NOTHING);

        verify(collections, never()).markReminded(any());
        assertThat(output).contains("nobody is set to get it");
    }

    //a failed read is an ERROR and the next pass runs
    @Test
    void should_never_fail_and_run_again_after_a_failed_read(final CapturedOutput output) {
        when(collections.collections(any(), any())).thenReturn(Mono.error(new IllegalStateException("answered 503")),
            Mono.just(List.of(regular())));

        expect(Outcome.NOTHING);
        assertThat(output).contains("The waste collection reminders failed - IllegalStateException: answered 503");
        expect(new Outcome(2, 1));
    }

    @Test
    void should_run_one_pass_at_a_time() {
        final Sinks.One<List<WasteCollection>> answer = Sinks.one();
        when(collections.collections(any(), any())).thenReturn(answer.asMono());

        final StepVerifier first = sut.run().as(StepVerifier::create).expectNext(new Outcome(2, 1)).expectComplete()
            .verifyLater();
        expect(Outcome.NOTHING);
        answer.tryEmitValue(List.of(regular()));
        first.verify(Duration.ofSeconds(5));

        verify(collections).collections(any(), any());
    }
}
