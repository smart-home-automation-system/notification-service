package cloud.cholewa.notification.household.sms;

import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.notification.household.HouseholdMessage;
import cloud.cholewa.notification.household.HouseholdMessages;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmsHouseholdTransportTest {

    private static final HouseholdNotification FINISHED = HouseholdNotification.builder()
        .event(HouseholdEvent.APPLIANCE_FINISHED).subject("Washing machine").deviceId(131L)
        .occurredAt(LocalDateTime.of(2026, 10, 26, 11, 30)).reminder(0).acknowledgePath("/room").build();
    private static final HouseholdMessage MESSAGE = HouseholdMessages.of(FINISHED);
    private static final SmsRecipients.Recipient OLA = new SmsRecipients.Recipient("Ola", "+48500000001");
    private static final SmsRecipients.Recipient JAN = new SmsRecipients.Recipient("Jan", "+48500000002");

    private final SmsRecipients recipients = mock(SmsRecipients.class);
    private final SmsApiClient client = mock(SmsApiClient.class);
    private final SmsHouseholdTransport sut = new SmsHouseholdTransport(recipients, client);

    @Test
    void should_be_named_sms_in_the_log() {
        assertThat(sut.name()).isEqualTo("sms");
    }

    @Test
    void should_text_every_member_at_home_the_words_of_the_message() {
        when(recipients.of(any())).thenReturn(Mono.just(List.of(OLA, JAN)));
        when(client.send(anyString(), anyString(), anyString())).thenReturn(Mono.just(true));

        sut.deliver(FINISHED, MESSAGE).as(StepVerifier::create).verifyComplete();

        verify(client).send("Ola", "+48500000001", "Pralka skończyła pracę - czas ją opróżnić.");
        verify(client).send(eq("Jan"), eq("+48500000002"), any());
    }

    //HAS-430: the smog is never texted - the dispatcher does not hand it over; the appliances still are
    @Test
    void should_never_carry_the_smog() {
        final HouseholdNotification smog = HouseholdNotification.builder()
            .event(HouseholdEvent.SMOG_WARNING).subject("Air quality sensor").deviceId(145L)
            .occurredAt(LocalDateTime.of(2026, 11, 12, 18, 20)).reminder(0).pm10(112).pm25(78).build();

        assertThat(sut.carries(smog)).isFalse();
        assertThat(sut.carries(smog.event(HouseholdEvent.SMOG_OVER))).isFalse();
        assertThat(sut.carries(FINISHED)).isTrue();
    }

    //HAS-451: nor the doorbell and the gate
    @Test
    void should_never_carry_the_intercom() {
        final HouseholdNotification ring = HouseholdNotification.builder()
            .event(HouseholdEvent.DOORBELL_RINGING).subject("Intercom").deviceId(146L)
            .occurredAt(LocalDateTime.of(2026, 11, 18, 8, 22)).reminder(0).build();

        assertThat(sut.carries(ring)).isFalse();
        assertThat(sut.carries(ring.event(HouseholdEvent.GATE_OPENED))).isFalse();
        verifyNoInteractions(recipients, client);
    }

    //HAS-472: of a garage gate only the first message of an alarm, to the members named for it
    @Test
    void should_carry_only_the_first_message_of_a_garage_alarm() {
        final HouseholdNotification cold = garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 0).temperature(7.5);
        when(recipients.of(cold)).thenReturn(Mono.just(List.of(JAN)));
        when(client.send(eq("Jan"), anyString(), anyString())).thenReturn(Mono.just(true));

        assertThat(sut.carries(cold)).isTrue();
        assertThat(sut.carries(garage(HouseholdEvent.GARAGE_GATE_OPEN_EMPTY_HOUSE, 0))).isTrue();
        assertThat(sut.carries(garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 1))).isFalse();
        assertThat(sut.carries(garage(HouseholdEvent.GARAGE_GATE_OPEN_LONG, 0))).isFalse();
        assertThat(sut.carries(garage(HouseholdEvent.GARAGE_GATE_CLOSED, 0))).isFalse();

        sut.deliver(cold, HouseholdMessages.of(cold)).as(StepVerifier::create).verifyComplete();

        verify(client).send("Jan", "+48500000002", "Brama garażowa Kate: Otwarta od 15 min, a na zewnątrz 7,5 °C - zamknij ją.");
    }

    //HAS-462: both events of a fire alarm are texted, the sentence names the detector and the room by itself
    @Test
    void should_text_both_events_of_a_fire_alarm() {
        final HouseholdNotification alarm = HouseholdNotification.builder()
            .event(HouseholdEvent.FIRE_ALARM).subject("Smoke detector").deviceId(151L).room(RoomName.KITCHEN)
            .occurredAt(LocalDateTime.of(2026, 11, 20, 19, 15)).reminder(0).build();
        when(recipients.of(alarm)).thenReturn(Mono.just(List.of(OLA, JAN)));
        when(client.send(anyString(), anyString(), anyString())).thenReturn(Mono.just(true));

        assertThat(sut.carries(alarm)).isTrue();
        assertThat(sut.carries(HouseholdNotification.builder().event(HouseholdEvent.FIRE_ALARM_OVER).subject("Smoke detector")
            .deviceId(151L).occurredAt(LocalDateTime.of(2026, 11, 20, 19, 20)).reminder(0).build())).isTrue();

        sut.deliver(alarm, HouseholdMessages.of(alarm)).as(StepVerifier::create).verifyComplete();

        final String text = "Alarm pożarowy: Czujka dymu w pomieszczeniu: kuchnia - alarm! Sprawdź natychmiast. Jeśli się pali, wyjdź z domu i dzwoń pod 112.";
        verify(client).send("Ola", "+48500000001", text);
        verify(client).send("Jan", "+48500000002", text);
    }

    //HAS-522: the start of load shedding and a load still at work go to the members at home, the title first; the end
    //is never texted
    @Test
    void should_text_load_shedding_to_the_members_at_home_but_never_its_end() {
        final HouseholdNotification started = loadShedding(HouseholdEvent.LOAD_SHEDDING_STARTED);
        when(recipients.of(started)).thenReturn(Mono.just(List.of(OLA)));
        when(client.send(anyString(), anyString(), anyString())).thenReturn(Mono.just(true));

        assertThat(sut.carries(started)).isTrue();
        assertThat(sut.carries(loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING))).isTrue();
        assertThat(sut.carries(loadShedding(HouseholdEvent.LOAD_SHEDDING_OVER))).isFalse();
        //HAS-566: a load cut after its work is Discord only, whoever is at home
        assertThat(sut.carries(loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT))).isFalse();

        sut.deliver(started, HouseholdMessages.of(started)).as(StepVerifier::create).verifyComplete();

        verify(client).send("Ola", "+48500000001", "Praca na baterii: Brak prądu z sieci - dom działa na baterii. Nie używaj płyty indukcyjnej ani piekarnika."
            + " Wyłączone: Czajnik.");
    }

    //HAS-546: of a room opening only the first message of the alarm, to the members named for it, the title first; a
    //repeat and the end never
    @Test
    void should_text_only_the_first_message_of_a_room_opening_alarm_with_its_title() {
        final HouseholdNotification cold = roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0);
        when(recipients.of(cold)).thenReturn(Mono.just(List.of(JAN)));
        when(client.send(eq("Jan"), anyString(), anyString())).thenReturn(Mono.just(true));

        assertThat(sut.carries(cold)).isTrue();
        assertThat(sut.carries(roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 1))).isFalse();
        assertThat(sut.carries(roomOpening(HouseholdEvent.ROOM_OPENING_CLOSED, 0))).isFalse();

        sut.deliver(cold, HouseholdMessages.of(cold)).as(StepVerifier::create).verifyComplete();

        verify(client).send("Jan", "+48500000002", "Drzwi: sanktuarium: Otwarte od 15 min, a na zewnątrz 7,5 °C - zamknij je.");
    }

    //nobody named for it is a setting to fix - no failure, Discord has the message
    @Test
    void should_text_nobody_when_none_is_named_for_a_room_opening_alarm() {
        final HouseholdNotification cold = roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0);
        when(recipients.of(cold)).thenReturn(Mono.just(List.of()));

        sut.deliver(cold, HouseholdMessages.of(cold)).as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(client);
    }

    //HAS-551: of the driveway gate only the first message of the alarm, to the members named for a garage alarm, the
    //title first; a repeat and the end never
    @Test
    void should_text_only_the_first_message_of_the_driveway_gate_alarm_with_its_title() {
        final HouseholdNotification open = driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0);
        when(recipients.of(open)).thenReturn(Mono.just(List.of(JAN)));
        when(client.send(eq("Jan"), anyString(), anyString())).thenReturn(Mono.just(true));

        assertThat(sut.carries(open)).isTrue();
        assertThat(sut.carries(driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 1))).isFalse();
        assertThat(sut.carries(driveway(HouseholdEvent.DRIVEWAY_GATE_CLOSED, 0))).isFalse();

        sut.deliver(open, HouseholdMessages.of(open)).as(StepVerifier::create).verifyComplete();

        verify(client).send("Jan", "+48500000002", "Brama wjazdowa: Otwarta od 15 min - zamknij ją.");
    }

    //nobody named for it is a setting to fix - no failure, Discord has the message
    @Test
    void should_text_nobody_when_none_is_named_for_the_driveway_gate_alarm() {
        final HouseholdNotification open = driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0);
        when(recipients.of(open)).thenReturn(Mono.just(List.of()));

        sut.deliver(open, HouseholdMessages.of(open)).as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(client);
    }

    private static HouseholdNotification driveway(final HouseholdEvent event, final int reminder) {
        return HouseholdNotification.builder()
            .event(event).subject("Driveway gate").deviceId(147L)
            .occurredAt(LocalDateTime.of(2026, 12, 1, 19, 15)).reminder(reminder)
            .openSince(LocalDateTime.of(2026, 12, 1, 19, 0)).build();
    }

    private static HouseholdNotification roomOpening(final HouseholdEvent event, final int reminder) {
        return HouseholdNotification.builder()
            .event(event).subject("Door").deviceId(162L).room(RoomName.SANCTUM)
            .occurredAt(LocalDateTime.of(2026, 12, 1, 19, 15)).reminder(reminder)
            .openSince(LocalDateTime.of(2026, 12, 1, 19, 0)).temperature(7.5).build();
    }

    //HAS-636: none of the three events of the rain is texted, and the recipients are not asked
    @Test
    void should_never_text_the_rain() {
        for (final HouseholdEvent event : List.of(
            HouseholdEvent.RAIN_STARTED, HouseholdEvent.RAIN_OVER, HouseholdEvent.ROOM_OPENING_OPEN_RAIN)) {
            assertThat(sut.carries(HouseholdNotification.builder().event(event).subject("Weather station").deviceId(76L)
                .occurredAt(LocalDateTime.of(2026, 12, 24, 13, 5)).reminder(0).build())).isFalse();
        }
        verifyNoInteractions(recipients, client);
    }

    //HAS-590: none of the three events of the sauna is texted, and the recipients are not asked
    @Test
    void should_never_text_the_sauna() {
        for (final HouseholdEvent event : List.of(
            HouseholdEvent.SAUNA_STARTED, HouseholdEvent.SAUNA_READY, HouseholdEvent.SAUNA_HEATING_STALLED)) {
            assertThat(sut.carries(HouseholdNotification.builder().event(event).subject("Sauna").deviceId(138L)
                .room(RoomName.SAUNA).occurredAt(LocalDateTime.of(2026, 12, 9, 18, 0)).reminder(0).temperature(72.0)
                .build())).isFalse();
        }
        verifyNoInteractions(recipients, client);
    }

    private static HouseholdNotification loadShedding(final HouseholdEvent event) {
        return HouseholdNotification.builder()
            .event(event).subject("SOLAX").deviceId(134L)
            .occurredAt(LocalDateTime.of(2026, 11, 28, 10, 0)).reminder(0).devices(List.of("Czajnik")).build();
    }

    private static HouseholdNotification garage(final HouseholdEvent event, final int reminder) {
        return HouseholdNotification.builder()
            .event(event).subject("Kate").deviceId(148L)
            .occurredAt(LocalDateTime.of(2026, 11, 18, 19, 15)).reminder(reminder)
            .openSince(LocalDateTime.of(2026, 11, 18, 19, 0)).build();
    }

    // Discord has the message
    @Test
    void should_text_nobody_while_nobody_is_at_home() {
        when(recipients.of(any())).thenReturn(Mono.just(List.of()));

        sut.deliver(FINISHED, MESSAGE).as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(client);
    }

    // never an SMS to everybody instead
    @Test
    void should_fail_when_it_cannot_learn_who_is_at_home() {
        when(recipients.of(any())).thenReturn(Mono.error(new IllegalStateException("presence-service answered 503")));

        sut.deliver(FINISHED, MESSAGE).as(StepVerifier::create).expectErrorMessage("presence-service answered 503").verify();

        verifyNoInteractions(client);
    }

    @Test
    void should_be_done_when_one_sms_went_out_and_fail_when_none_did() {
        when(recipients.of(any())).thenReturn(Mono.just(List.of(OLA, JAN)));
        when(client.send(eq("Ola"), anyString(), anyString())).thenReturn(Mono.just(false));
        when(client.send(eq("Jan"), anyString(), anyString())).thenReturn(Mono.just(true), Mono.just(false));

        sut.deliver(FINISHED, MESSAGE).as(StepVerifier::create).verifyComplete();
        sut.deliver(FINISHED, MESSAGE).as(StepVerifier::create).expectErrorMessage("No SMS was accepted by SMSAPI").verify();
    }

    @Test
    void should_cut_a_text_to_one_sms_by_code_points() {
        final HouseholdMessage longOne = new HouseholdMessage("Dryer", "ą".repeat(200), "26.10.2026 11:30", 0);
        final HouseholdMessage shortOne = new HouseholdMessage("Dryer", "  krótko  ", "26.10.2026 11:30", 0);

        assertThat(SmsText.of(longOne)).hasSize(SmsText.MAX_LENGTH).endsWith("…");
        assertThat(SmsText.of(shortOne)).isEqualTo("krótko");
    }

    @Test
    void should_refuse_to_start_without_the_token_or_the_sender() {
        assertThatThrownBy(() -> SmsConfig.checked(" ", "household.sms.token"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("household.sms.token is required while household.sms.enabled is on");
        assertThat(SmsConfig.checked(" smart-home ", "household.sms.sender")).isEqualTo("smart-home");
    }
}
