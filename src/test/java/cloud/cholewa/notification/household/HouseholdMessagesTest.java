package cloud.cholewa.notification.household;

import cloud.cholewa.home.model.GateOpenSource;
import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.home.model.RoomName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

//The Polish words of the household channel, written out: they are the owner's call, made on a real
//message, and a change of them is a change of this test
class HouseholdMessagesTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 10, 24, 19, 5);

    @Test
    void should_say_that_an_appliance_finished_and_needs_emptying() {
        final HouseholdMessage message = HouseholdMessages.of(notification("Dishwasher", HouseholdEvent.APPLIANCE_FINISHED, 0));

        assertThat(message.title()).isEqualTo("Zmywarka");
        assertThat(message.text()).isEqualTo("Zmywarka skończyła pracę - czas ją opróżnić.");
        assertThat(message.footer()).isEqualTo("24.10.2026 19:05");
        assertThat(message.color()).isEqualTo(HouseholdMessages.FINISHED_COLOR);
    }

    //the payload carries the number of the reminder, not how many there will be
    @Test
    void should_remind_with_the_number_of_the_reminder() {
        final HouseholdMessage message = HouseholdMessages.of(notification("Washing machine", HouseholdEvent.APPLIANCE_REMINDER, 2));

        assertThat(message.text()).isEqualTo("Pralka wciąż czeka na opróżnienie (przypomnienie 2).");
        assertThat(message.color()).isEqualTo(HouseholdMessages.REMINDER_COLOR);
    }

    @Test
    void should_thank_when_somebody_acknowledged() {
        final HouseholdMessage message = HouseholdMessages.of(notification("Dryer", HouseholdEvent.APPLIANCE_ACKNOWLEDGED, 3));

        assertThat(message.text()).isEqualTo("Suszarka opróżniona - dziękujemy!");
        assertThat(message.color()).isEqualTo(HouseholdMessages.ACKNOWLEDGED_COLOR);
    }

    //HAS-347: who acknowledged it - after the verb, so neither the case of the name nor a gender matters
    @Test
    void should_name_who_acknowledged_it() {
        assertThat(HouseholdMessages.of(acknowledged("Dryer", "Anna")).text())
            .isEqualTo("Suszarka opróżniona - potwierdza Anna. Dziękujemy!");
        assertThat(HouseholdMessages.of(acknowledged("Coffee machine", "Jan")).text())
            .isEqualTo("Coffee machine - potwierdza Jan. Dziękujemy!");
    }

    //nobody known, or a blank name: the sentences without anybody
    @Test
    void should_thank_without_a_name_when_nobody_is_known() {
        assertThat(HouseholdMessages.of(acknowledged("Dryer", null)).text()).isEqualTo("Suszarka opróżniona - dziękujemy!");
        assertThat(HouseholdMessages.of(acknowledged("Dryer", "  ")).text()).isEqualTo("Suszarka opróżniona - dziękujemy!");
        assertThat(HouseholdMessages.of(acknowledged("Coffee machine", null)).text())
            .isEqualTo("Coffee machine - potwierdzone, dziękujemy.");
    }

    //only the acknowledgement names anybody
    @Test
    void should_name_nobody_in_the_other_events() {
        final HouseholdNotification finished = notification("Dryer", HouseholdEvent.APPLIANCE_FINISHED, 0).member("Anna");

        assertThat(HouseholdMessages.of(finished).text()).doesNotContain("Anna");
    }

    //the registry names them in English; a Polish name, or another case, reads the same
    @ParameterizedTest
    @CsvSource({
        "Washing machine, Pralka", "WASHING MACHINE, Pralka", "' pralka ', Pralka",
        "Dryer, Suszarka", "suszarka, Suszarka",
        "Dishwasher, Zmywarka", "Zmywarka, Zmywarka"})
    void should_name_the_three_appliances_in_polish(final String registryName, final String polish) {
        assertThat(HouseholdMessages.of(notification(registryName, HouseholdEvent.APPLIANCE_FINISHED, 0)).title())
            .isEqualTo(polish);
    }

    //a device the service does not know keeps its name, in sentences without a gendered verb
    @Test
    void should_word_another_device_without_a_gendered_verb() {
        final String name = "Coffee machine";

        assertThat(HouseholdMessages.of(notification(name, HouseholdEvent.APPLIANCE_FINISHED, 0)))
            .extracting(HouseholdMessage::title, HouseholdMessage::text)
            .containsExactly(name, "Koniec pracy: Coffee machine - wymaga opróżnienia.");
        assertThat(HouseholdMessages.of(notification(name, HouseholdEvent.APPLIANCE_REMINDER, 2)).text())
            .isEqualTo("Przypomnienie 2: Coffee machine nadal czeka na opróżnienie.");
        assertThat(HouseholdMessages.of(notification(name, HouseholdEvent.APPLIANCE_ACKNOWLEDGED, 3)).text())
            .isEqualTo("Coffee machine - potwierdzone, dziękujemy.");
    }

    //every event of an appliance has words, a title and a footer - the smog (HAS-430) and the intercom (HAS-451) have
    //their own tests
    @ParameterizedTest
    @EnumSource(value = HouseholdEvent.class, names = {"SMOG_WARNING", "SMOG_OVER", "DOORBELL_RINGING", "GATE_OPENED", "GARAGE_GATE_OPEN_COLD",
        "GARAGE_GATE_OPEN_EMPTY_HOUSE", "GARAGE_GATE_OPEN_LONG", "GARAGE_GATE_CLOSED", "FIRE_ALARM", "FIRE_ALARM_OVER",
        "LOAD_SHEDDING_STARTED", "LOAD_SHEDDING_DEVICE_RUNNING", "LOAD_SHEDDING_OVER", "LOAD_SHEDDING_DEVICE_CUT",
        "ROOM_OPENING_OPEN_COLD", "ROOM_OPENING_CLOSED", "DRIVEWAY_GATE_OPEN_LONG", "DRIVEWAY_GATE_CLOSED",
        "SAUNA_STARTED", "SAUNA_READY", "SAUNA_HEATING_STALLED", "RAIN_STARTED", "RAIN_OVER", "ROOM_OPENING_OPEN_RAIN"},
        mode = EnumSource.Mode.EXCLUDE)
    void should_word_every_event(final HouseholdEvent event) {
        final HouseholdMessage message = HouseholdMessages.of(notification("Dishwasher", event, 1));

        assertThat(message.title()).isEqualTo("Zmywarka");
        assertThat(message.text()).contains("Zmywarka").isNotBlank();
        assertThat(message.footer()).isEqualTo("24.10.2026 19:05");
    }

    //and the same for a device without a Polish name
    @ParameterizedTest
    @EnumSource(value = HouseholdEvent.class, names = {"SMOG_WARNING", "SMOG_OVER", "DOORBELL_RINGING", "GATE_OPENED", "GARAGE_GATE_OPEN_COLD",
        "GARAGE_GATE_OPEN_EMPTY_HOUSE", "GARAGE_GATE_OPEN_LONG", "GARAGE_GATE_CLOSED", "FIRE_ALARM", "FIRE_ALARM_OVER",
        "LOAD_SHEDDING_STARTED", "LOAD_SHEDDING_DEVICE_RUNNING", "LOAD_SHEDDING_OVER", "LOAD_SHEDDING_DEVICE_CUT",
        "ROOM_OPENING_OPEN_COLD", "ROOM_OPENING_CLOSED", "DRIVEWAY_GATE_OPEN_LONG", "DRIVEWAY_GATE_CLOSED",
        "SAUNA_STARTED", "SAUNA_READY", "SAUNA_HEATING_STALLED", "RAIN_STARTED", "RAIN_OVER", "ROOM_OPENING_OPEN_RAIN"},
        mode = EnumSource.Mode.EXCLUDE)
    void should_word_every_event_of_another_device(final HouseholdEvent event) {
        final HouseholdMessage message = HouseholdMessages.of(notification("Coffee machine", event, 1));

        assertThat(message.title()).isEqualTo("Coffee machine");
        assertThat(message.text()).contains("Coffee machine").isNotBlank();
        assertThat(message.footer()).isEqualTo("24.10.2026 19:05");
    }

    @Test
    void should_tell_the_three_events_apart_by_color() {
        assertThat(Set.of(
            HouseholdMessages.FINISHED_COLOR, HouseholdMessages.REMINDER_COLOR, HouseholdMessages.ACKNOWLEDGED_COLOR
        )).hasSize(3);
    }

    //HAS-430: the smog outside, worded with its particles - bad in amber
    @Test
    void should_warn_about_smog_with_its_particles() {
        final HouseholdMessage message = HouseholdMessages.of(smog(HouseholdEvent.SMOG_WARNING, 112, 78));

        assertThat(message.title()).isEqualTo("Air quality sensor");
        assertThat(message.text()).isEqualTo("Smog na zewnątrz: PM10 112 µg/m³, PM2.5 78 µg/m³ - poziom zły. Zamknij okna i nie wietrz.");
        assertThat(message.footer()).isEqualTo("24.10.2026 19:05");
        assertThat(message.color()).isEqualTo(HouseholdMessages.SMOG_BAD_COLOR);
    }

    //very bad by the GIOS index: above 150 of PM10 or above 110 of PM2.5 - in red
    @ParameterizedTest
    @CsvSource({"151, 80", "120, 111"})
    void should_call_the_smog_very_bad_above_the_index(final int pm10, final int pm25) {
        final HouseholdMessage message = HouseholdMessages.of(smog(HouseholdEvent.SMOG_WARNING, pm10, pm25));

        assertThat(message.text()).contains("poziom bardzo zły");
        assertThat(message.color()).isEqualTo(HouseholdMessages.SMOG_VERY_BAD_COLOR);
    }

    //a message without the numbers is still worded
    @Test
    void should_word_the_smog_without_the_numbers() {
        assertThat(HouseholdMessages.of(smog(HouseholdEvent.SMOG_WARNING, null, null)).text())
            .isEqualTo("Smog na zewnątrz - poziom zły. Zamknij okna i nie wietrz.");
        assertThat(HouseholdMessages.of(smog(HouseholdEvent.SMOG_WARNING, null, 60)).text())
            .isEqualTo("Smog na zewnątrz: PM2.5 60 µg/m³ - poziom zły. Zamknij okna i nie wietrz.");
        assertThat(HouseholdMessages.of(smog(HouseholdEvent.SMOG_OVER, null, null)).text())
            .isEqualTo("Powietrze na zewnątrz znów w normie.");
    }

    @Test
    void should_say_when_the_air_is_fine_again() {
        final HouseholdMessage message = HouseholdMessages.of(smog(HouseholdEvent.SMOG_OVER, 35, 20));

        assertThat(message.text()).isEqualTo("Powietrze na zewnątrz znów w normie (PM10 35 µg/m³).");
        assertThat(message.color()).isEqualTo(HouseholdMessages.ACKNOWLEDGED_COLOR);
    }

    //the smog is never texted - the rule the transports ask
    @Test
    void should_tell_the_smog_apart_from_the_appliances() {
        assertThat(HouseholdMessages.isSmog(smog(HouseholdEvent.SMOG_WARNING, 1, 1))).isTrue();
        assertThat(HouseholdMessages.isSmog(smog(HouseholdEvent.SMOG_OVER, 1, 1))).isTrue();
        assertThat(HouseholdMessages.isSmog(notification("Dryer", HouseholdEvent.APPLIANCE_FINISHED, 0))).isFalse();
    }

    //HAS-451: a ring at the gate, told by what it is - not by the registry name of the station
    @Test
    void should_word_a_ring_at_the_gate() {
        final HouseholdMessage message = HouseholdMessages.of(notification("Intercom", HouseholdEvent.DOORBELL_RINGING, 0));

        assertThat(message.title()).isEqualTo("Domofon");
        assertThat(message.text()).isEqualTo("Ktoś dzwoni do bramy.");
        assertThat(message.footer()).isEqualTo("24.10.2026 19:05");
        assertThat(message.color()).isEqualTo(HouseholdMessages.DOORBELL_COLOR);
    }

    //an opening of the gate says where from: the screen, the application by a member, a wall panel (HAS-481,
    //HAS-498), or nothing known
    @Test
    void should_word_an_opening_of_the_gate_by_where_it_came_from() {
        final HouseholdNotification opened = notification("Gate", HouseholdEvent.GATE_OPENED, 0);

        assertThat(HouseholdMessages.of(opened.source(GateOpenSource.SCREEN)).text())
            .isEqualTo("Brama otwarta z ekranu domofonu.");
        assertThat(HouseholdMessages.of(opened.source(GateOpenSource.DASHBOARD).member(" Anna ")).text())
            .isEqualTo("Brama otwarta z aplikacji - otwiera Anna.");
        assertThat(HouseholdMessages.of(opened.source(GateOpenSource.DASHBOARD).member(" ")).text())
            .isEqualTo("Brama otwarta z aplikacji.");
        assertThat(HouseholdMessages.of(opened.source(GateOpenSource.PANEL).member(null)).text())
            .isEqualTo("Brama otwarta z panelu ściennego.");
        assertThat(HouseholdMessages.of(opened.source(null).member(null)).text()).isEqualTo("Brama otwarta.");
        assertThat(HouseholdMessages.of(opened).title()).isEqualTo("Brama");
        assertThat(HouseholdMessages.of(opened).color()).isEqualTo(HouseholdMessages.GATE_OPENED_COLOR);
    }

    //the intercom is never texted and has a channel of its own - the rule the transports ask
    @Test
    void should_tell_the_intercom_apart_from_the_rest() {
        assertThat(HouseholdMessages.isIntercom(notification("Intercom", HouseholdEvent.DOORBELL_RINGING, 0))).isTrue();
        assertThat(HouseholdMessages.isIntercom(notification("Gate", HouseholdEvent.GATE_OPENED, 0))).isTrue();
        assertThat(HouseholdMessages.isIntercom(smog(HouseholdEvent.SMOG_WARNING, 1, 1))).isFalse();
        assertThat(HouseholdMessages.isIntercom(notification("Dryer", HouseholdEvent.APPLIANCE_FINISHED, 0))).isFalse();
    }

    //HAS-472: a garage gate left open, worded on the intercom channel - the words are the owner's call on a real message
    @Test
    void should_word_a_garage_gate_left_open() {
        final HouseholdNotification cold = garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 0, 15).temperature(7.46);
        final HouseholdNotification empty = garage(HouseholdEvent.GARAGE_GATE_OPEN_EMPTY_HOUSE, 0, 5);
        final HouseholdNotification open = garage(HouseholdEvent.GARAGE_GATE_OPEN_LONG, 0, 30);
        final HouseholdNotification closed = garage(HouseholdEvent.GARAGE_GATE_CLOSED, 0, 42);

        assertThat(HouseholdMessages.of(cold).title()).isEqualTo("Brama garażowa Kate");
        assertThat(HouseholdMessages.of(cold).text()).isEqualTo("Otwarta od 15 min, a na zewnątrz 7,5 °C - zamknij ją.");
        assertThat(HouseholdMessages.of(empty).text())
            .isEqualTo("Otwarta od 5 min, a w domu nikogo nie ma - zamknij ją.");
        assertThat(HouseholdMessages.of(open).text()).isEqualTo("Otwarta od 30 min.");
        assertThat(HouseholdMessages.of(closed).text()).isEqualTo("Zamknięta po 42 min.");
        assertThat(HouseholdMessages.of(cold).footer()).isEqualTo("24.10.2026 19:05");
    }

    //HAS-551: the driveway gate left open, on the intercom channel as "Brama wjazdowa" - never its registry name; the
    //words are the owner's call on a real message
    @Test
    void should_word_the_driveway_gate_left_open() {
        final HouseholdNotification open = driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0, 30);
        final HouseholdNotification repeat = driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 2, 75);
        final HouseholdNotification closed = driveway(HouseholdEvent.DRIVEWAY_GATE_CLOSED, 0, 42);

        assertThat(HouseholdMessages.of(open).title()).isEqualTo("Brama wjazdowa");
        assertThat(HouseholdMessages.of(open).text()).isEqualTo("Otwarta od 30 min - zamknij ją.");
        assertThat(HouseholdMessages.of(repeat).text()).isEqualTo("Otwarta od 1 h 15 min - zamknij ją. (przypomnienie 2)");
        assertThat(HouseholdMessages.of(closed).title()).isEqualTo("Brama wjazdowa");
        assertThat(HouseholdMessages.of(closed).text()).isEqualTo("Zamknięta po 42 min.");
        assertThat(HouseholdMessages.of(open).footer()).isEqualTo("24.10.2026 19:05");
        assertThat(HouseholdMessages.of(notification("Driveway gate", HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0)).text())
            .isEqualTo("Otwarta - zamknij ją.");
        assertThat(HouseholdMessages.of(notification(null, HouseholdEvent.DRIVEWAY_GATE_CLOSED, 0)).text())
            .isEqualTo("Zamknięta.");
    }

    //the alarm in red, the end in green; on the intercom channel; texted only the first message of the alarm
    @Test
    void should_colour_and_text_the_driveway_gate_as_a_garage_alarm() {
        assertThat(HouseholdMessages.of(driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0, 30)).color())
            .isEqualTo(HouseholdMessages.DRIVEWAY_ALARM_COLOR);
        assertThat(HouseholdMessages.of(driveway(HouseholdEvent.DRIVEWAY_GATE_CLOSED, 0, 30)).color())
            .isEqualTo(HouseholdMessages.DRIVEWAY_CLOSED_COLOR);
        assertThat(HouseholdMessages.isIntercom(driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0, 30))).isTrue();
        assertThat(HouseholdMessages.isIntercom(driveway(HouseholdEvent.DRIVEWAY_GATE_CLOSED, 0, 30))).isTrue();
        assertThat(HouseholdMessages.isGarageGate(driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0, 30))).isFalse();
        assertThat(HouseholdMessages.isTexted(driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0, 30))).isTrue();
        assertThat(HouseholdMessages.isTexted(driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 1, 45))).isFalse();
        assertThat(HouseholdMessages.isTexted(driveway(HouseholdEvent.DRIVEWAY_GATE_CLOSED, 0, 30))).isFalse();
    }

    //a repeat says its number, an hour is an hour, and what the payload leaves out is left out of the words
    @Test
    void should_word_a_repeat_and_the_hours_and_what_is_missing() {
        assertThat(HouseholdMessages.of(garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 2, 75).temperature(-3.0)).text())
            .isEqualTo("Otwarta od 1 h 15 min, a na zewnątrz -3,0 °C - zamknij ją. (przypomnienie 2)");
        assertThat(HouseholdMessages.of(garage(HouseholdEvent.GARAGE_GATE_OPEN_LONG, 1, 120)).text())
            .isEqualTo("Otwarta od 2 h. (przypomnienie 1)");
        assertThat(HouseholdMessages.of(notification("Kate", HouseholdEvent.GARAGE_GATE_OPEN_COLD, 0)).text())
            .isEqualTo("Otwarta, a na zewnątrz jest zimno - zamknij ją.");
        assertThat(HouseholdMessages.of(notification("Kate", HouseholdEvent.GARAGE_GATE_CLOSED, 0)).text())
            .isEqualTo("Zamknięta.");
        assertThat(HouseholdMessages.of(notification(" ", HouseholdEvent.GARAGE_GATE_CLOSED, 0)).title())
            .isEqualTo("Brama garażowa");
    }

    //the night the clocks go back (2026-10-25, 03:00 becomes 02:00) 01:30 to 03:30 of the house is three hours
    @Test
    void should_count_the_hour_the_clocks_go_back() {
        final HouseholdNotification closed = HouseholdNotification.builder()
            .event(HouseholdEvent.GARAGE_GATE_CLOSED).subject("Kate").deviceId(148L).reminder(0)
            .openSince(LocalDateTime.of(2026, 10, 25, 1, 30)).occurredAt(LocalDateTime.of(2026, 10, 25, 3, 30)).build();

        assertThat(HouseholdMessages.of(closed).text()).isEqualTo("Zamknięta po 3 h.");
    }

    @Test
    void should_colour_the_alarms_red_the_warning_amber_and_the_end_green() {
        assertThat(HouseholdMessages.of(garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 0, 15)).color())
            .isEqualTo(HouseholdMessages.GARAGE_ALARM_COLOR);
        assertThat(HouseholdMessages.of(garage(HouseholdEvent.GARAGE_GATE_OPEN_EMPTY_HOUSE, 0, 5)).color())
            .isEqualTo(HouseholdMessages.GARAGE_ALARM_COLOR);
        assertThat(HouseholdMessages.of(garage(HouseholdEvent.GARAGE_GATE_OPEN_LONG, 0, 30)).color())
            .isEqualTo(HouseholdMessages.GARAGE_WARNING_COLOR);
        assertThat(HouseholdMessages.of(garage(HouseholdEvent.GARAGE_GATE_CLOSED, 0, 30)).color())
            .isEqualTo(HouseholdMessages.GARAGE_CLOSED_COLOR);
    }

    //on the intercom channel; texted only the first message of an alarm (owner, 2026-11-18)
    @Test
    void should_text_only_the_first_message_of_a_garage_alarm() {
        assertThat(HouseholdMessages.isIntercom(garage(HouseholdEvent.GARAGE_GATE_OPEN_LONG, 0, 30))).isTrue();
        assertThat(HouseholdMessages.isTexted(garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 0, 15))).isTrue();
        assertThat(HouseholdMessages.isTexted(garage(HouseholdEvent.GARAGE_GATE_OPEN_EMPTY_HOUSE, 0, 5))).isTrue();
        assertThat(HouseholdMessages.isTexted(garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 1, 45))).isFalse();
        assertThat(HouseholdMessages.isTexted(garage(HouseholdEvent.GARAGE_GATE_OPEN_LONG, 0, 30))).isFalse();
        assertThat(HouseholdMessages.isTexted(garage(HouseholdEvent.GARAGE_GATE_CLOSED, 0, 30))).isFalse();
        assertThat(HouseholdMessages.isTexted(notification("Intercom", HouseholdEvent.DOORBELL_RINGING, 0))).isFalse();
        assertThat(HouseholdMessages.isTexted(smog(HouseholdEvent.SMOG_WARNING, 1, 1))).isFalse();
        assertThat(HouseholdMessages.isTexted(notification("Dryer", HouseholdEvent.APPLIANCE_FINISHED, 0))).isTrue();
    }

    //HAS-462: a fire alarm - the detector in Polish, the room after a colon; the words are the owner's call on a real message
    @Test
    void should_word_a_fire_alarm_and_its_end() {
        final HouseholdMessage alarm = HouseholdMessages.of(fire(HouseholdEvent.FIRE_ALARM, "Smoke detector", RoomName.KITCHEN));
        final HouseholdMessage over = HouseholdMessages.of(fire(HouseholdEvent.FIRE_ALARM_OVER, "Smoke detector", RoomName.KITCHEN));

        assertThat(alarm.title()).isEqualTo("Alarm pożarowy");
        assertThat(alarm.text())
            .isEqualTo("Czujka dymu w pomieszczeniu: kuchnia - alarm! Sprawdź natychmiast. Jeśli się pali, wyjdź z domu i dzwoń pod 112.");
        assertThat(alarm.color()).isEqualTo(HouseholdMessages.FIRE_ALARM_COLOR);
        assertThat(alarm.footer()).isEqualTo("24.10.2026 19:05");
        assertThat(over.title()).isEqualTo("Koniec alarmu pożarowego");
        assertThat(over.text()).isEqualTo("Czujka dymu w pomieszczeniu: kuchnia - alarm ustał.");
        assertThat(over.color()).isEqualTo(HouseholdMessages.FIRE_ALARM_OVER_COLOR);
    }

    //the three kinds by their Polish names whatever the case, any other name as it comes, a missing room left out
    @Test
    void should_name_the_detector_and_leave_out_a_room_not_known() {
        assertThat(HouseholdMessages.of(fire(HouseholdEvent.FIRE_ALARM_OVER, "CO detector", RoomName.BOILER)).text())
            .isEqualTo("Czujka czadu w pomieszczeniu: kotłownia - alarm ustał.");
        assertThat(HouseholdMessages.of(fire(HouseholdEvent.FIRE_ALARM_OVER, "heat detector", RoomName.SAUNA)).text())
            .isEqualTo("Czujka temperatury w pomieszczeniu: sauna - alarm ustał.");
        assertThat(HouseholdMessages.of(fire(HouseholdEvent.FIRE_ALARM_OVER, "Czujka w kuchni", RoomName.LIVIA)).text())
            .isEqualTo("Czujka w kuchni w pomieszczeniu: pokój Livii - alarm ustał.");
        assertThat(HouseholdMessages.of(fire(HouseholdEvent.FIRE_ALARM_OVER, "Smoke detector", null)).text())
            .isEqualTo("Czujka dymu - alarm ustał.");
    }

    //every room has its Polish name, written out - a room added to the SDK stops the compiler in the switch
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "LOFT|strych", "WARDROBE|garderoba", "BEDROOM|sypialnia", "LIVIA|pokój Livii", "TOBI|pokój Tobiego",
        "OFFICE|gabinet", "BATHROOM_UP|łazienka na piętrze", "HALL_UP|korytarz na piętrze", "STAIRS|schody",
        "KITCHEN|kuchnia", "LIVING_ROOM|salon", "CINEMA|kino", "HALL_DOWN|korytarz na parterze",
        "BATHROOM_DOWN|łazienka na parterze", "ENTRANCE|wiatrołap", "GARAGE|garaż", "BOILER|kotłownia", "GARDEN|ogród",
        "SAUNA|sauna", "SANCTUM|sanktuarium"})
    void should_name_every_room_in_polish(final RoomName room, final String polish) {
        assertThat(HouseholdMessages.roomInPolish(room)).isEqualTo(polish);
    }

    @Test
    void should_have_written_out_every_room() {
        assertThat(RoomName.values()).hasSize(20);
    }

    //both events texted, on the household channel - not the intercom
    @Test
    void should_text_both_events_of_a_fire_alarm() {
        assertThat(HouseholdMessages.isTexted(fire(HouseholdEvent.FIRE_ALARM, "Smoke detector", RoomName.KITCHEN))).isTrue();
        assertThat(HouseholdMessages.isTexted(fire(HouseholdEvent.FIRE_ALARM_OVER, "Smoke detector", RoomName.KITCHEN))).isTrue();
        assertThat(HouseholdMessages.isIntercom(fire(HouseholdEvent.FIRE_ALARM, "Smoke detector", RoomName.KITCHEN))).isFalse();
        assertThat(HouseholdMessages.isFire(notification("Dryer", HouseholdEvent.APPLIANCE_FINISHED, 0))).isFalse();
    }

    //HAS-522: load shedding - told by what it is, the loads after a colon as energy-service names them; the words are
    //the owner's call on a real message
    @Test
    void should_word_the_start_of_load_shedding() {
        final HouseholdMessage started = HouseholdMessages.of(
            loadShedding(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of("Czajnik", "Pralka")));

        assertThat(started.title()).isEqualTo("Praca na baterii");
        assertThat(started.text()).isEqualTo("Brak prądu z sieci - dom działa na baterii. Nie używaj płyty indukcyjnej ani piekarnika."
            + " Wyłączone: Czajnik, Pralka.");
        assertThat(started.color()).isEqualTo(HouseholdMessages.LOAD_SHEDDING_STARTED_COLOR);
        assertThat(started.footer()).isEqualTo("24.10.2026 19:05");
        assertThat(HouseholdMessages.of(loadShedding(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of())).text())
            .isEqualTo("Brak prądu z sieci - dom działa na baterii. Nie używaj płyty indukcyjnej ani piekarnika.");
    }

    //one load and more agree in number; the names are never declined
    @Test
    void should_ask_to_stop_a_load_still_at_work() {
        final HouseholdMessage one = HouseholdMessages.of(
            loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("Zmywarka")));

        assertThat(one.title()).isEqualTo("Praca na baterii");
        assertThat(one.text())
            .isEqualTo("Wciąż pracuje: Zmywarka. Zatrzymaj je, jeśli możesz - zostanie wyłączone, gdy skończy pracę.");
        assertThat(one.color()).isEqualTo(HouseholdMessages.LOAD_SHEDDING_DEVICE_RUNNING_COLOR);
        assertThat(HouseholdMessages.of(
            loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of("Zmywarka", "Pralka"))).text())
            .isEqualTo("Wciąż pracują: Zmywarka, Pralka. Zatrzymaj je, jeśli możesz - zostaną wyłączone, gdy skończą pracę.");
        assertThat(HouseholdMessages.of(loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of())).text())
            .isEqualTo("Wciąż pracuje: urządzenie. Zatrzymaj je, jeśli możesz - zostanie wyłączone, gdy skończy pracę.");
    }

    @Test
    void should_say_that_the_grid_is_back_and_the_loads_on() {
        final HouseholdMessage over = HouseholdMessages.of(
            loadShedding(HouseholdEvent.LOAD_SHEDDING_OVER, List.of("Czajnik", "Pralka")));

        assertThat(over.title()).isEqualTo("Prąd z sieci wrócił");
        assertThat(over.text()).isEqualTo("Urządzenia znów włączone: Czajnik, Pralka.");
        assertThat(over.color()).isEqualTo(HouseholdMessages.LOAD_SHEDDING_OVER_COLOR);
        assertThat(HouseholdMessages.of(loadShedding(HouseholdEvent.LOAD_SHEDDING_OVER, List.of())).text())
            .isEqualTo("Urządzenia znów włączone.");
    }

    //HAS-566: the loads cut once their work finished - "wyłączone" fits one load and more; the owner's call on a real
    //message
    @Test
    void should_say_which_loads_were_cut_after_their_work() {
        final HouseholdMessage one = HouseholdMessages.of(
            loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of("Zmywarka")));

        assertThat(one.title()).isEqualTo("Praca na baterii");
        assertThat(one.text()).isEqualTo("Wyłączone po zakończeniu pracy: Zmywarka.");
        assertThat(one.color()).isEqualTo(HouseholdMessages.LOAD_SHEDDING_DEVICE_CUT_COLOR);
        assertThat(one.footer()).isEqualTo("24.10.2026 19:05");
        assertThat(HouseholdMessages.of(
            loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of("Zmywarka", "Pralka"))).text())
            .isEqualTo("Wyłączone po zakończeniu pracy: Zmywarka, Pralka.");
        assertThat(HouseholdMessages.of(loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of(" "))).text())
            .isEqualTo("Urządzenie wyłączone po zakończeniu pracy.");
    }

    //a blank name says nothing, so it is left out rather than shown as an empty place in the list
    @Test
    void should_leave_out_a_blank_load() {
        assertThat(HouseholdMessages.of(loadShedding(HouseholdEvent.LOAD_SHEDDING_OVER, List.of(" ", " Czajnik "))).text())
            .isEqualTo("Urządzenia znów włączone: Czajnik.");
    }

    //the subject is the inverter: never read as an appliance, even when it has the name of one
    @Test
    void should_word_load_shedding_whatever_the_subject() {
        final HouseholdNotification started = loadShedding(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of("Pralka"))
            .subject("Dishwasher");

        assertThat(HouseholdMessages.of(started).title()).isEqualTo("Praca na baterii");
    }

    //the start and a load still at work texted, the end and a load cut after its work (HAS-566) never; on the household
    //channel, not the intercom
    @Test
    void should_text_load_shedding_but_its_end() {
        assertThat(HouseholdMessages.isTexted(loadShedding(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of()))).isTrue();
        assertThat(HouseholdMessages.isTexted(loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING, List.of()))).isTrue();
        assertThat(HouseholdMessages.isTexted(loadShedding(HouseholdEvent.LOAD_SHEDDING_OVER, List.of()))).isFalse();
        final HouseholdNotification cut = loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT, List.of());
        assertThat(HouseholdMessages.isTexted(cut)).isFalse();
        assertThat(HouseholdMessages.isIntercom(cut)).isFalse();
        assertThat(HouseholdMessages.isLoadShedding(cut)).isTrue();
        assertThat(HouseholdMessages.isIntercom(loadShedding(HouseholdEvent.LOAD_SHEDDING_STARTED, List.of()))).isFalse();
        assertThat(HouseholdMessages.isLoadShedding(loadShedding(HouseholdEvent.LOAD_SHEDDING_OVER, List.of()))).isTrue();
        assertThat(HouseholdMessages.isLoadShedding(notification("Dryer", HouseholdEvent.APPLIANCE_FINISHED, 0))).isFalse();
    }

    //HAS-546: a room opening left open in the cold - the sensor in Polish, its room after a colon, the words of the garage
    //gate; the words are the owner's call on a real message
    @Test
    void should_word_a_room_opening_left_open_in_the_cold() {
        final HouseholdMessage cold = HouseholdMessages.of(
            roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0, 15).temperature(7.46));
        final HouseholdMessage closed = HouseholdMessages.of(roomOpening(HouseholdEvent.ROOM_OPENING_CLOSED, 0, 42));

        assertThat(cold.title()).isEqualTo("Drzwi: sanktuarium");
        assertThat(cold.text()).isEqualTo("Otwarte od 15 min, a na zewnątrz 7,5 °C - zamknij je.");
        assertThat(cold.color()).isEqualTo(HouseholdMessages.ROOM_OPENING_ALARM_COLOR);
        assertThat(cold.footer()).isEqualTo("24.10.2026 19:05");
        assertThat(closed.title()).isEqualTo("Drzwi: sanktuarium");
        assertThat(closed.text()).isEqualTo("Zamknięte po 42 min.");
        assertThat(closed.color()).isEqualTo(HouseholdMessages.ROOM_OPENING_CLOSED_COLOR);
    }

    //a repeat says its number; the window by its Polish name, any other name as it comes; what the payload leaves out
    //is left out of the words
    @Test
    void should_word_a_repeat_of_a_room_opening_and_what_is_missing() {
        assertThat(HouseholdMessages.of(roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 2, 75).temperature(-3.0)).text())
            .isEqualTo("Otwarte od 1 h 15 min, a na zewnątrz -3,0 °C - zamknij je. (przypomnienie 2)");
        assertThat(HouseholdMessages.of(roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0, 15)
            .subject(" WINDOW ").room(RoomName.BEDROOM)).title()).isEqualTo("Okno: sypialnia");
        assertThat(HouseholdMessages.of(roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0, 15)
            .subject("Balkon")).title()).isEqualTo("Balkon: sanktuarium");
        assertThat(HouseholdMessages.of(notification("Door", HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0)))
            .extracting(HouseholdMessage::title, HouseholdMessage::text)
            .containsExactly("Drzwi", "Otwarte, a na zewnątrz jest zimno - zamknij je.");
        assertThat(HouseholdMessages.of(notification(" ", HouseholdEvent.ROOM_OPENING_CLOSED, 0)))
            .extracting(HouseholdMessage::title, HouseholdMessage::text)
            .containsExactly("Okno lub drzwi", "Zamknięte.");
    }

    //the subject is the sensor: never read as an appliance, even when it has the name of one
    @Test
    void should_word_a_room_opening_whatever_the_subject() {
        assertThat(HouseholdMessages.of(roomOpening(HouseholdEvent.ROOM_OPENING_CLOSED, 0, 5).subject("Dishwasher")).text())
            .isEqualTo("Zamknięte po 5 min.");
    }

    //on the household channel, not the intercom; only the first message of the alarm texted, the end never
    @Test
    void should_text_only_the_first_message_of_a_room_opening_alarm() {
        assertThat(HouseholdMessages.isIntercom(roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0, 15))).isFalse();
        assertThat(HouseholdMessages.isTexted(roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 0, 15))).isTrue();
        assertThat(HouseholdMessages.isTexted(roomOpening(HouseholdEvent.ROOM_OPENING_OPEN_COLD, 1, 45))).isFalse();
        assertThat(HouseholdMessages.isTexted(roomOpening(HouseholdEvent.ROOM_OPENING_CLOSED, 0, 45))).isFalse();
        assertThat(HouseholdMessages.isRoomOpening(roomOpening(HouseholdEvent.ROOM_OPENING_CLOSED, 0, 45))).isTrue();
        assertThat(HouseholdMessages.isRoomOpeningAlarm(roomOpening(HouseholdEvent.ROOM_OPENING_CLOSED, 0, 45))).isFalse();
        assertThat(HouseholdMessages.isRoomOpening(garage(HouseholdEvent.GARAGE_GATE_OPEN_COLD, 0, 15))).isFalse();
    }

    //HAS-590: the sauna lit, ready and not warming up, with the temperature of its cabin in the decimal comma; the words
    //are the owner's call on a real message
    @Test
    void should_word_the_three_events_of_the_sauna() {
        final HouseholdMessage started = HouseholdMessages.of(sauna(HouseholdEvent.SAUNA_STARTED).temperature(32.46));
        final HouseholdMessage ready = HouseholdMessages.of(sauna(HouseholdEvent.SAUNA_READY).temperature(72.0));
        final HouseholdMessage stalled = HouseholdMessages.of(sauna(HouseholdEvent.SAUNA_HEATING_STALLED).temperature(41.0));

        assertThat(started)
            .extracting(HouseholdMessage::title, HouseholdMessage::text, HouseholdMessage::footer, HouseholdMessage::color)
            .containsExactly("Sauna", "Sauna rozpalona - w kabinie 32,5 °C.", "24.10.2026 19:05",
                HouseholdMessages.SAUNA_STARTED_COLOR);
        assertThat(ready)
            .extracting(HouseholdMessage::title, HouseholdMessage::text, HouseholdMessage::color)
            .containsExactly("Sauna", "Sauna gotowa - w kabinie 72,0 °C.", HouseholdMessages.SAUNA_READY_COLOR);
        assertThat(stalled)
            .extracting(HouseholdMessage::title, HouseholdMessage::text, HouseholdMessage::color)
            .containsExactly("Sauna", "Sauna się nie nagrzewa (w kabinie 41,0 °C) - dołóż do pieca albo sprawdź drzwi.",
                HouseholdMessages.SAUNA_HEATING_STALLED_COLOR);
    }

    //a message without the temperature is still worded; the subject is never read as an appliance
    @Test
    void should_word_the_sauna_without_its_temperature_whatever_the_subject() {
        assertThat(HouseholdMessages.of(sauna(HouseholdEvent.SAUNA_STARTED)).text()).isEqualTo("Sauna rozpalona.");
        assertThat(HouseholdMessages.of(sauna(HouseholdEvent.SAUNA_READY)).text()).isEqualTo("Sauna gotowa.");
        assertThat(HouseholdMessages.of(sauna(HouseholdEvent.SAUNA_HEATING_STALLED)).text())
            .isEqualTo("Sauna się nie nagrzewa - dołóż do pieca albo sprawdź drzwi.");
        assertThat(HouseholdMessages.of(sauna(HouseholdEvent.SAUNA_READY).subject("Dishwasher")).title()).isEqualTo("Sauna");
    }

    //the sauna is never texted, and told on the household channel, not the intercom
    @ParameterizedTest
    @EnumSource(value = HouseholdEvent.class, names = {"SAUNA_STARTED", "SAUNA_READY", "SAUNA_HEATING_STALLED"})
    void should_never_text_the_sauna(final HouseholdEvent event) {
        assertThat(HouseholdMessages.isTexted(sauna(event))).isFalse();
        assertThat(HouseholdMessages.isIntercom(sauna(event))).isFalse();
        assertThat(HouseholdMessages.isSauna(sauna(event))).isTrue();
    }

    @Test
    void should_tell_the_three_events_of_the_sauna_apart_by_color() {
        assertThat(Set.of(HouseholdMessages.SAUNA_STARTED_COLOR, HouseholdMessages.SAUNA_READY_COLOR,
            HouseholdMessages.SAUNA_HEATING_STALLED_COLOR)).hasSize(3);
        assertThat(HouseholdMessages.isSauna(notification("Dryer", HouseholdEvent.APPLIANCE_FINISHED, 0))).isFalse();
    }

    //HAS-636: the start of the rain with what is known of the watched openings - those open with their rooms, all
    //closed (an empty list never travels), a read that failed, and a message that says nothing of them
    @Test
    void should_word_the_start_of_the_rain_with_the_watched_openings() {
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_STARTED).openingsKnown(true)
            .devices(List.of("Window: living room", "Door: sanctum (?)"))))
            .extracting(HouseholdMessage::title, HouseholdMessage::text, HouseholdMessage::footer, HouseholdMessage::color)
            .containsExactly("Deszcz", "Zaczęło padać o 19:05. Otwarte: okno (salon), drzwi (sanktuarium) (?).", "24.10.2026 19:05",
                HouseholdMessages.RAIN_STARTED_COLOR);
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_STARTED).openingsKnown(true)).text())
            .isEqualTo("Zaczęło padać o 19:05. Pilnowane okna są zamknięte.");
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_STARTED).openingsKnown(false)).text())
            .isEqualTo("Zaczęło padać o 19:05. Stanu okien nie udało się odczytać.");
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_STARTED)).text()).isEqualTo("Zaczęło padać o 19:05.");
    }

    //the nine watched openings as the registry names them, then an opening without a room, of another name, or of a room
    //this version does not know
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Bedroom door: bedroom|drzwi (sypialnia)", "Bedroom window main: bedroom|okno główne (sypialnia)",
        "Bedroom window second: bedroom (?)|okno drugie (sypialnia) (?)",
        "Wardrobe roof window front: wardrobe|okno dachowe przednie (garderoba)",
        "Wardrobe roof window rear: wardrobe|okno dachowe tylne (garderoba)",
        "Livia roof window: livia|okno dachowe (pokój Livii)",
        "Bathroom up roof window: bathroom up|okno dachowe (łazienka na piętrze)",
        "Cinema window left: cinema|okno lewe (kino)", "Cinema window right: cinema|okno prawe (kino)",
        "Window|okno", "window: bathroom up|okno (łazienka na piętrze)", "Door (?)|drzwi (?)", "Roof: loft|Roof (strych)",
        "Window: winter garden|Window: winter garden", "Window: |Window:"})
    void should_name_an_open_opening_with_what_it_knows_of_it(final String device, final String named) {
        assertThat(HouseholdMessages.of(
            rain(HouseholdEvent.RAIN_STARTED).openingsKnown(true).devices(List.of(device))).text())
            .isEqualTo("Zaczęło padać o 19:05. Otwarte: " + named + ".");
    }

    //the title of an opening opened while it rains tells its room once
    @Test
    void should_title_an_opening_named_with_its_room_by_the_room_alone() {
        final HouseholdNotification opened = rain(HouseholdEvent.ROOM_OPENING_OPEN_RAIN)
            .subject("Bedroom window main").room(RoomName.BEDROOM);

        assertThat(HouseholdMessages.of(opened).title()).isEqualTo("Okno główne: sypialnia");
        assertThat(HouseholdMessages.of(opened.subject("Bedroom hatch")).title()).isEqualTo("Bedroom hatch: sypialnia");
        assertThat(HouseholdMessages.of(opened.subject("Bedroom door").room(null)).title()).isEqualTo("Bedroom door");
    }

    //the end with the amount in the decimal comma and how long it rained; what the message does not carry is left out,
    //and so is the time of a rain that started and rose last in the same minute
    @Test
    void should_word_the_end_of_the_rain_with_what_the_message_carries() {
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_OVER).rainfall(2.3).openSince(AT.minusMinutes(70))))
            .extracting(HouseholdMessage::title, HouseholdMessage::text, HouseholdMessage::color)
            .containsExactly("Deszcz", "Przestało padać o 19:05 - spadło 2,3 mm w 1 h 10 min.",
                HouseholdMessages.RAIN_OVER_COLOR);
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_OVER).rainfall(2.3)).text())
            .isEqualTo("Przestało padać o 19:05 - spadło 2,3 mm.");
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_OVER).openSince(AT.minusMinutes(70))).text())
            .isEqualTo("Przestało padać o 19:05 - padało 1 h 10 min.");
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_OVER).rainfall(0.1).openSince(AT)).text())
            .isEqualTo("Przestało padać o 19:05 - spadło 0,1 mm.");
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.RAIN_OVER)).text()).isEqualTo("Przestało padać o 19:05.");
    }

    //an opening opened while it rains: the title of the one left open in the cold
    @Test
    void should_word_an_opening_opened_while_it_rains() {
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.ROOM_OPENING_OPEN_RAIN).subject("Window").room(RoomName.LIVING_ROOM)))
            .extracting(HouseholdMessage::title, HouseholdMessage::text, HouseholdMessage::color)
            .containsExactly("Okno: salon", "Otwarte, a pada - zamknij je.", HouseholdMessages.RAIN_OPENING_COLOR);
        assertThat(HouseholdMessages.of(rain(HouseholdEvent.ROOM_OPENING_OPEN_RAIN).subject("Roof")).title())
            .isEqualTo("Roof");
    }

    //the rain is never texted, and is neither of the intercom nor an alarm of the cold
    @ParameterizedTest
    @EnumSource(value = HouseholdEvent.class, names = {"RAIN_STARTED", "RAIN_OVER", "ROOM_OPENING_OPEN_RAIN"})
    void should_never_text_the_rain(final HouseholdEvent event) {
        assertThat(HouseholdMessages.isTexted(rain(event))).isFalse();
        assertThat(HouseholdMessages.isRain(rain(event))).isTrue();
        assertThat(HouseholdMessages.isIntercom(rain(event))).isFalse();
        assertThat(HouseholdMessages.isRoomOpening(rain(event))).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = HouseholdEvent.class, names = {"RAIN_STARTED", "RAIN_OVER", "ROOM_OPENING_OPEN_RAIN"},
        mode = EnumSource.Mode.EXCLUDE)
    void should_take_no_other_event_for_the_rain(final HouseholdEvent event) {
        assertThat(HouseholdMessages.isRain(notification("Dryer", event, 0))).isFalse();
    }

    private static HouseholdNotification rain(final HouseholdEvent event) {
        return notification("Weather station", event, 0).deviceId(76L);
    }

    private static HouseholdNotification sauna(final HouseholdEvent event) {
        return notification("Sauna", event, 0).deviceId(138L).room(RoomName.SAUNA);
    }

    private static HouseholdNotification roomOpening(final HouseholdEvent event, final int reminder, final int openMinutes) {
        return notification("Door", event, reminder).room(RoomName.SANCTUM).openSince(AT.minusMinutes(openMinutes));
    }

    private static HouseholdNotification loadShedding(final HouseholdEvent event, final List<String> devices) {
        return notification("SOLAX", event, 0).devices(devices);
    }

    private static HouseholdNotification fire(final HouseholdEvent event, final String detector, final RoomName room) {
        return notification(detector, event, 0).room(room);
    }

    private static HouseholdNotification garage(final HouseholdEvent event, final int reminder, final int openMinutes) {
        return notification("Kate", event, reminder).openSince(AT.minusMinutes(openMinutes));
    }

    private static HouseholdNotification driveway(final HouseholdEvent event, final int reminder, final int openMinutes) {
        return notification("Driveway gate", event, reminder).openSince(AT.minusMinutes(openMinutes));
    }

    private static HouseholdNotification smog(final HouseholdEvent event, final Integer pm10, final Integer pm25) {
        return notification("Air quality sensor", event, 0).pm10(pm10).pm25(pm25);
    }

    private static HouseholdNotification acknowledged(final String subject, final String member) {
        return notification(subject, HouseholdEvent.APPLIANCE_ACKNOWLEDGED, 2).member(member);
    }

    private static HouseholdNotification notification(final String subject, final HouseholdEvent event, final int reminder) {
        return HouseholdNotification.builder()
            .event(event).subject(subject).deviceId(64L).occurredAt(AT).reminder(reminder).build();
    }
}
