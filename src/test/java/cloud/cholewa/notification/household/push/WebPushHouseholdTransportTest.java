package cloud.cholewa.notification.household.push;

import cloud.cholewa.notification.household.members.HouseholdRegistryClient;
import cloud.cholewa.notification.household.members.PresentMembersClient;
import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.home.model.PushSubscription;
import cloud.cholewa.home.model.PushSubscriptionKeys;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.notification.household.HouseholdMessage;
import cloud.cholewa.notification.household.HouseholdMessages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;

class WebPushHouseholdTransportTest {

    private static final String APPLE = "https://web.push.apple.com/QGuQyavXutnMH";
    private static final String GOOGLE = "https://fcm.googleapis.com/fcm/send/abc";
    private static final HouseholdNotification FINISHED = HouseholdNotification.builder()
        .event(HouseholdEvent.APPLIANCE_FINISHED)
        .subject("Dishwasher")
        .deviceId(133L)
        .occurredAt(LocalDateTime.of(2026, 10, 25, 14, 45))
        .reminder(0)
        .acknowledgePath("/room")
        .build();
    private static final HouseholdMessage MESSAGE = HouseholdMessages.of(FINISHED);

    private final PresentMembersClient presentMembers = mock(PresentMembersClient.class);
    private final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
    private final PushSubscriptionsClient subscriptions = mock(PushSubscriptionsClient.class);
    private final WebPushSender sender = mock(WebPushSender.class);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private WebPushHouseholdTransport sut;

    @BeforeEach
    void setUp() {
        sut = new WebPushHouseholdTransport(presentMembers, registry, subscriptions, sender,
            List.of("push.apple.com", " FCM.googleapis.com "), jsonMapper);
    }

    @Test
    void should_be_named_push_in_the_log() {
        assertThat(sut.name()).isEqualTo("push");
    }

    private static HouseholdNotification intercom(final HouseholdEvent event) {
        return HouseholdNotification.builder().event(event).subject("Intercom").deviceId(146L)
            .occurredAt(LocalDateTime.of(2026, 11, 18, 8, 22)).reminder(0).acknowledgePath("/gate").build();
    }

    //HAS-451: a ring reaches every switched-on member, at home or not - presence-service is not asked
    @Test
    void should_push_the_doorbell_to_every_switched_on_member_at_home_or_not() {
        final HouseholdNotification ring = intercom(HouseholdEvent.DOORBELL_RINGING);
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", null, true, "resident"),
            new HouseholdRegistryClient.Member("Jan", "+48500000002", false, "admin"),
            new HouseholdRegistryClient.Member("Ewa", null, true, "admin"))));
        when(subscriptions.ofMembers(List.of("Ola", "Ewa"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(ring, HouseholdMessages.of(ring)).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender).send(any(), any(), payload.capture());
        final JsonNode shown = jsonMapper.readTree(payload.getValue()).get("notification");
        assertThat(shown.get("title").asString()).isEqualTo("Domofon");
        assertThat(shown.get("tag").asString()).isEqualTo("doorbell-146");
        assertThat(shown.get("requireInteraction").asBoolean()).isTrue();
        assertThat(shown.get("data").get("path").asString()).isEqualTo("/gate");
        verifyNoInteractions(presentMembers);
    }

    //a registry that cannot be read fails the transport - never a push to the members at home instead
    @Test
    void should_fail_the_doorbell_when_the_registry_cannot_be_read() {
        final HouseholdNotification ring = intercom(HouseholdEvent.DOORBELL_RINGING);
        when(registry.members()).thenReturn(Mono.error(new IllegalStateException("database-service answered 503")));

        sut.deliver(ring, HouseholdMessages.of(ring)).as(StepVerifier::create).verifyError(IllegalStateException.class);

        verifyNoInteractions(presentMembers, sender);
    }

    //HAS-472: a garage gate left open reaches every switched-on member, at home or not - nobody at home is one of its
    //alarms; a repeat replaces the message of the same gate and sounds again
    @Test
    void should_push_a_garage_gate_left_open_to_every_switched_on_member() {
        final HouseholdNotification empty = HouseholdNotification.builder()
            .event(HouseholdEvent.GARAGE_GATE_OPEN_EMPTY_HOUSE).subject("Kate").deviceId(148L)
            .occurredAt(LocalDateTime.of(2026, 11, 18, 19, 5)).reminder(1)
            .openSince(LocalDateTime.of(2026, 11, 18, 18, 30)).acknowledgePath("/gate").build();
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", null, true, "resident"),
            new HouseholdRegistryClient.Member("Jan", null, false, "admin"))));
        when(subscriptions.ofMembers(List.of("Ola"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(empty, HouseholdMessages.of(empty)).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender).send(any(), any(), payload.capture());
        final JsonNode shown = jsonMapper.readTree(payload.getValue()).get("notification");
        assertThat(shown.get("title").asString()).isEqualTo("Brama garażowa Kate");
        assertThat(shown.get("tag").asString()).isEqualTo("garage-gate-148");
        assertThat(shown.get("renotify").asBoolean()).isTrue();
        assertThat(shown.get("data").get("path").asString()).isEqualTo("/gate");
        verifyNoInteractions(presentMembers);
    }

    //HAS-551: the driveway gate left open reaches every switched-on member, at home or not; a repeat replaces the message
    //before it and sounds again, and opens the page of acknowledgePath
    @Test
    void should_push_the_driveway_gate_left_open_to_every_switched_on_member() {
        final HouseholdNotification open = HouseholdNotification.builder()
            .event(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG).subject("Driveway gate").deviceId(147L)
            .occurredAt(LocalDateTime.of(2026, 12, 1, 19, 5)).reminder(1)
            .openSince(LocalDateTime.of(2026, 12, 1, 18, 30)).acknowledgePath("/gate").build();
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", null, true, "resident"),
            new HouseholdRegistryClient.Member("Jan", null, false, "admin"))));
        when(subscriptions.ofMembers(List.of("Ola"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(open, HouseholdMessages.of(open)).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender).send(any(), any(), payload.capture());
        final JsonNode shown = jsonMapper.readTree(payload.getValue()).get("notification");
        assertThat(shown.get("title").asString()).isEqualTo("Brama wjazdowa");
        assertThat(shown.get("tag").asString()).isEqualTo("driveway-gate-147");
        assertThat(shown.get("renotify").asBoolean()).isTrue();
        assertThat(shown.get("data").get("path").asString()).isEqualTo("/gate");
        verifyNoInteractions(presentMembers);
    }

    //HAS-590: the sauna reaches every switched-on member, at home or not; ready replaces the start of the same session
    //and sounds again
    @Test
    void should_push_the_sauna_to_every_switched_on_member() {
        final HouseholdNotification ready = HouseholdNotification.builder()
            .event(HouseholdEvent.SAUNA_READY).subject("Sauna").deviceId(138L).room(RoomName.SAUNA)
            .occurredAt(LocalDateTime.of(2026, 12, 9, 18, 40)).reminder(0).temperature(72.0).build();
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", null, true, "resident"),
            new HouseholdRegistryClient.Member("Jan", null, false, "admin"))));
        when(subscriptions.ofMembers(List.of("Ola"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(ready, HouseholdMessages.of(ready)).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender).send(any(), any(), payload.capture());
        final JsonNode shown = jsonMapper.readTree(payload.getValue()).get("notification");
        assertThat(shown.get("title").asString()).isEqualTo("Sauna");
        assertThat(shown.get("body").asString()).isEqualTo("Sauna gotowa - w kabinie 72,0 °C.");
        assertThat(shown.get("tag").asString()).isEqualTo("sauna-138");
        assertThat(shown.get("renotify").asBoolean()).isTrue();
        assertThat(sut.carries(ready)).isTrue();
        assertThat(sut.carries(intercom(HouseholdEvent.SAUNA_STARTED))).isTrue();
        assertThat(sut.carries(intercom(HouseholdEvent.SAUNA_HEATING_STALLED))).isTrue();
        verifyNoInteractions(presentMembers);
    }

    //HAS-636: the rain reaches the administrators alone - switched on, at home or not, never a resident; the end
    //replaces the start silently, an opening has a tag of its own and sounds; each opens the weather page
    @Test
    void should_push_the_rain_to_the_switched_on_administrators_alone() {
        final HouseholdNotification started = rain(HouseholdEvent.RAIN_STARTED, 76L);
        final HouseholdNotification over = rain(HouseholdEvent.RAIN_OVER, 76L);
        final HouseholdNotification opening = rain(HouseholdEvent.ROOM_OPENING_OPEN_RAIN, 162L);
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", "+48500000001", true, "resident"),
            new HouseholdRegistryClient.Member("Jan", "+48500000002", false, "admin"),
            new HouseholdRegistryClient.Member("Ewa", null, true, "admin"))));
        when(subscriptions.ofMembers(List.of("Ewa"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        for (final HouseholdNotification rain : List.of(started, over, opening)) {
            assertThat(sut.carries(rain)).isTrue();
            sut.deliver(rain, HouseholdMessages.of(rain)).as(StepVerifier::create).verifyComplete();
        }

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender, times(3)).send(any(), any(), payload.capture());
        verify(subscriptions, times(3)).ofMembers(List.of("Ewa"));
        final List<JsonNode> shown = payload.getAllValues().stream()
            .map(bytes -> jsonMapper.readTree(bytes).get("notification"))
            .toList();
        assertThat(shown).extracting(node -> node.get("tag").asString())
            .containsExactly("rain-76", "rain-76", "rain-opening-162");
        assertThat(shown).extracting(node -> node.get("renotify").asBoolean()).containsExactly(true, false, true);
        assertThat(shown).extracting(node -> node.get("requireInteraction").asBoolean()).containsExactly(true, false, true);
        assertThat(shown).extracting(node -> node.get("data").get("path").asString()).containsOnly("/weather");
        verifyNoInteractions(presentMembers);
    }

    //no administrator switched on is nobody to reach - never the members at home instead
    @Test
    void should_push_the_rain_to_nobody_without_an_administrator() {
        final HouseholdNotification started = rain(HouseholdEvent.RAIN_STARTED, 76L);
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", null, true, "resident"))));

        sut.deliver(started, HouseholdMessages.of(started)).as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(presentMembers, subscriptions, sender);
    }

    private static HouseholdNotification rain(final HouseholdEvent event, final long deviceId) {
        return HouseholdNotification.builder()
            .event(event).subject("Weather station").deviceId(deviceId)
            .occurredAt(LocalDateTime.of(2026, 12, 24, 13, 5)).reminder(0).build();
    }

    //HAS-462: a fire alarm reaches every switched-on member, at home or not, sounds and stays on the screen; its end
    //replaces it on the same tag, silently
    @Test
    void should_push_a_fire_alarm_and_its_end_to_every_switched_on_member() {
        final HouseholdNotification alarm = fire(HouseholdEvent.FIRE_ALARM);
        final HouseholdNotification over = fire(HouseholdEvent.FIRE_ALARM_OVER);
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", null, true, "resident"),
            new HouseholdRegistryClient.Member("Jan", null, false, "admin"))));
        when(subscriptions.ofMembers(List.of("Ola"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(alarm, HouseholdMessages.of(alarm)).as(StepVerifier::create).verifyComplete();
        sut.deliver(over, HouseholdMessages.of(over)).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender, times(2)).send(any(), any(), payload.capture());
        final JsonNode shownAlarm = jsonMapper.readTree(payload.getAllValues().get(0)).get("notification");
        final JsonNode shownOver = jsonMapper.readTree(payload.getAllValues().get(1)).get("notification");
        assertThat(shownAlarm.get("title").asString()).isEqualTo("Alarm pożarowy");
        assertThat(shownAlarm.get("tag").asString()).isEqualTo("fire-151");
        assertThat(shownAlarm.get("renotify").asBoolean()).isTrue();
        assertThat(shownAlarm.get("requireInteraction").asBoolean()).isTrue();
        assertThat(shownOver.get("tag").asString()).isEqualTo("fire-151");
        assertThat(shownOver.get("renotify").asBoolean()).isFalse();
        assertThat(sut.carries(over)).isTrue();
        verifyNoInteractions(presentMembers);
    }

    //HAS-522: load shedding goes to the members at home - the registry is not asked; one tag on the phone, the end
    //replaces the start silently
    @Test
    void should_push_load_shedding_to_the_members_at_home_and_replace_it_with_its_end() {
        final HouseholdNotification started = loadShedding(HouseholdEvent.LOAD_SHEDDING_STARTED);
        final HouseholdNotification over = loadShedding(HouseholdEvent.LOAD_SHEDDING_OVER);
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(List.of("Ola"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(started, HouseholdMessages.of(started)).as(StepVerifier::create).verifyComplete();
        sut.deliver(over, HouseholdMessages.of(over)).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender, times(2)).send(any(), any(), payload.capture());
        final JsonNode shownStarted = jsonMapper.readTree(payload.getAllValues().get(0)).get("notification");
        final JsonNode shownOver = jsonMapper.readTree(payload.getAllValues().get(1)).get("notification");
        assertThat(shownStarted.get("title").asString()).isEqualTo("Praca na baterii");
        assertThat(shownStarted.get("tag").asString()).isEqualTo("load-shedding-134");
        assertThat(shownStarted.get("renotify").asBoolean()).isTrue();
        assertThat(shownOver.get("title").asString()).isEqualTo("Prąd z sieci wrócił");
        assertThat(shownOver.get("tag").asString()).isEqualTo("load-shedding-134");
        assertThat(shownOver.get("renotify").asBoolean()).isFalse();
        assertThat(shownOver.get("requireInteraction").asBoolean()).isFalse();
        assertThat(sut.carries(started)).isTrue();
        assertThat(sut.carries(loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING))).isTrue();
        assertThat(sut.carries(over)).isTrue();
        verifyNoInteractions(registry);
    }

    //HAS-566: a load cut after its work is Discord only - never pushed, whoever is at home
    @Test
    void should_never_push_a_load_cut_after_its_work() {
        assertThat(sut.carries(loadShedding(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT))).isFalse();
        verifyNoInteractions(presentMembers, registry, subscriptions, sender);
    }

    private static HouseholdNotification loadShedding(final HouseholdEvent event) {
        return HouseholdNotification.builder().event(event).subject("SOLAX").deviceId(134L)
            .occurredAt(LocalDateTime.of(2026, 11, 28, 10, 0)).reminder(0).devices(List.of("Czajnik")).build();
    }

    //HAS-546: a room opening left open in the cold reaches every switched-on member, at home or not; a repeat replaces
    //the message of the same sensor and sounds again
    @Test
    void should_push_a_room_opening_left_open_to_every_switched_on_member() {
        final HouseholdNotification cold = HouseholdNotification.builder()
            .event(HouseholdEvent.ROOM_OPENING_OPEN_COLD).subject("Door").deviceId(162L).room(RoomName.SANCTUM)
            .occurredAt(LocalDateTime.of(2026, 12, 1, 19, 45)).reminder(1).temperature(7.5)
            .openSince(LocalDateTime.of(2026, 12, 1, 19, 0)).build();
        when(registry.members()).thenReturn(Mono.just(List.of(
            new HouseholdRegistryClient.Member("Ola", null, true, "resident"),
            new HouseholdRegistryClient.Member("Jan", null, false, "admin"))));
        when(subscriptions.ofMembers(List.of("Ola"))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(cold, HouseholdMessages.of(cold)).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender).send(any(), any(), payload.capture());
        final JsonNode shown = jsonMapper.readTree(payload.getValue()).get("notification");
        assertThat(shown.get("title").asString()).isEqualTo("Drzwi: sanktuarium");
        assertThat(shown.get("tag").asString()).isEqualTo("room-opening-162");
        assertThat(shown.get("renotify").asBoolean()).isTrue();
        verifyNoInteractions(presentMembers);
    }

    private static HouseholdNotification fire(final HouseholdEvent event) {
        return HouseholdNotification.builder().event(event).subject("Smoke detector").deviceId(151L)
            .room(RoomName.KITCHEN).occurredAt(LocalDateTime.of(2026, 11, 20, 19, 15)).reminder(0).build();
    }

    //the opening of the gate and the end of a garage gate, a room opening or the driveway gate are never pushed; every
    //other event is
    @Test
    void should_carry_every_event_but_the_opening_of_the_gate() {
        assertThat(sut.carries(intercom(HouseholdEvent.GARAGE_GATE_CLOSED))).isFalse();
        assertThat(sut.carries(intercom(HouseholdEvent.ROOM_OPENING_CLOSED))).isFalse();
        assertThat(sut.carries(intercom(HouseholdEvent.ROOM_OPENING_OPEN_COLD))).isTrue();
        assertThat(sut.carries(intercom(HouseholdEvent.GARAGE_GATE_OPEN_LONG))).isTrue();
        assertThat(sut.carries(intercom(HouseholdEvent.DRIVEWAY_GATE_CLOSED))).isFalse();
        assertThat(sut.carries(intercom(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG))).isTrue();
        assertThat(sut.carries(intercom(HouseholdEvent.GATE_OPENED))).isFalse();
        assertThat(sut.carries(intercom(HouseholdEvent.DOORBELL_RINGING))).isTrue();
        assertThat(sut.carries(FINISHED)).isTrue();
    }

    @Test
    void should_push_to_every_browser_of_the_members_at_home() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola", "Jan")));
        when(subscriptions.ofMembers(List.of("Ola", "Jan"))).thenReturn(Mono.just(List.of(subscription(APPLE), subscription(GOOGLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        final ArgumentCaptor<URI> endpoints = ArgumentCaptor.forClass(URI.class);
        verify(sender, times(2)).send(endpoints.capture(), any(), any());
        assertThat(endpoints.getAllValues()).extracting(URI::toString).containsExactlyInAnyOrder(APPLE, GOOGLE);
    }

    //the payload in the shape the service worker of Angular shows by itself
    @Test
    void should_send_the_words_of_the_household_message_with_the_page_to_open() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(any())).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(FINISHED, MESSAGE).as(StepVerifier::create).verifyComplete();

        final ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(sender).send(any(), any(), payload.capture());
        final JsonNode shown = jsonMapper.readTree(payload.getValue()).get("notification");
        assertThat(shown.get("title").asString()).isEqualTo("Zmywarka");
        assertThat(shown.get("body").asString()).isEqualTo("Zmywarka skończyła pracę - czas ją opróżnić.");
        assertThat(shown.get("tag").asString()).isEqualTo("appliance-133");
        assertThat(shown.get("renotify").asBoolean()).isTrue();
        assertThat(shown.get("requireInteraction").asBoolean()).isTrue();
        assertThat(shown.get("data").get("path").asString()).isEqualTo("/room");
        assertThat(shown.get("data").get("onActionClick").get("default").get("operation").asString())
            .isEqualTo("navigateLastFocusedOrOpen");
        assertThat(shown.get("data").get("onActionClick").get("default").get("url").asString()).isEqualTo("/room");
    }

    @Test
    void should_open_the_start_page_of_a_message_with_nothing_to_acknowledge() {
        final HouseholdNotification acknowledged = HouseholdNotification.builder()
            .event(HouseholdEvent.APPLIANCE_ACKNOWLEDGED).subject("Dishwasher").deviceId(133L)
            .occurredAt(LocalDateTime.of(2026, 10, 25, 15, 20)).reminder(1).build();

        final JsonNode shown = jsonMapper.readTree(PushPayload.of(acknowledged, HouseholdMessages.of(acknowledged), jsonMapper))
            .get("notification");

        assertThat(shown.get("data").get("path").asString()).isEqualTo("/");
    }

    //nobody at home is no failure: the Discord channel has the message
    @Test
    void should_push_nothing_while_nobody_is_at_home() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of()));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        verifyNoInteractions(subscriptions, sender);
    }

    //never a push to everybody instead
    @Test
    void should_fail_when_it_cannot_learn_who_is_at_home() {
        when(presentMembers.present()).thenReturn(Mono.error(new IllegalStateException("presence-service answered 503")));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .expectErrorMessage("presence-service answered 503")
            .verify();

        verifyNoInteractions(subscriptions, sender);
    }

    @Test
    void should_leave_out_a_member_whose_name_holds_a_comma() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola", "Kowalski, Jan")));
        when(subscriptions.ofMembers(List.of("Ola"))).thenReturn(Mono.just(List.of()));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        verify(subscriptions).ofMembers(List.of("Ola"));
    }

    //the registry takes any https address a browser gives: only the push services are posted to
    @Test
    void should_never_post_to_an_endpoint_outside_the_push_services() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(any())).thenReturn(Mono.just(List.of(
            subscription("https://evil.example.com/push.apple.com"),
            subscription("https://push.apple.com.evil.example.com/x"),
            subscription("http://web.push.apple.com/plain"),
            subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        final ArgumentCaptor<URI> endpoints = ArgumentCaptor.forClass(URI.class);
        verify(sender).send(endpoints.capture(), any(), any());
        assertThat(endpoints.getValue()).hasToString(APPLE);
    }

    @Test
    void should_remove_a_subscription_the_push_service_dropped_and_still_count_the_others() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(any())).thenReturn(Mono.just(List.of(subscription(APPLE), subscription(GOOGLE))));
        when(sender.send(eq(URI.create(APPLE)), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.GONE));
        when(sender.send(eq(URI.create(GOOGLE)), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));
        when(subscriptions.remove(APPLE)).thenReturn(Mono.empty());

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        verify(subscriptions).remove(APPLE);
        verify(subscriptions, never()).remove(GOOGLE);
    }

    //the next message that finds it tries again
    @Test
    void should_not_fail_the_message_when_the_removal_of_a_dropped_subscription_fails() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(any())).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.GONE));
        when(subscriptions.remove(APPLE)).thenReturn(Mono.error(new IllegalStateException("database-service answered 500")));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();
    }

    @Test
    void should_fail_when_no_browser_at_home_took_the_message() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(any())).thenReturn(Mono.just(List.of(subscription(APPLE), subscription(GOOGLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.FAILED));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .expectErrorMessage("No browser at home took the push message")
            .verify();
    }

    @Test
    void should_be_done_when_one_browser_took_it_and_another_failed() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(any())).thenReturn(Mono.just(List.of(subscription(APPLE), subscription(GOOGLE))));
        when(sender.send(eq(URI.create(APPLE)), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.FAILED));
        when(sender.send(eq(URI.create(GOOGLE)), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();
    }

    @Test
    void should_be_done_when_the_members_at_home_have_no_browser_subscribed() {
        when(presentMembers.present()).thenReturn(Mono.just(List.of("Ola")));
        when(subscriptions.ofMembers(any())).thenReturn(Mono.just(List.of()));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        verifyNoInteractions(sender);
    }

    //nobody has to act on the acknowledgement: it replaces the notification without a sound
    @Test
    void should_replace_the_notification_silently_with_the_acknowledgement() {
        final HouseholdNotification acknowledged = HouseholdNotification.builder()
            .event(HouseholdEvent.APPLIANCE_ACKNOWLEDGED).subject("Dishwasher").deviceId(133L)
            .occurredAt(LocalDateTime.of(2026, 10, 25, 22, 30)).reminder(2).build();
        final HouseholdNotification reminder = HouseholdNotification.builder()
            .event(HouseholdEvent.APPLIANCE_REMINDER).subject("Dishwasher").deviceId(133L)
            .occurredAt(LocalDateTime.of(2026, 10, 25, 15, 15)).reminder(1).acknowledgePath("/room").build();

        assertThat(shown(acknowledged).get("renotify").asBoolean()).isFalse();
        assertThat(shown(acknowledged).get("requireInteraction").asBoolean()).isFalse();
        assertThat(shown(acknowledged).get("tag").asString()).isEqualTo("appliance-133");
        assertThat(shown(reminder).get("renotify").asBoolean()).isTrue();
        assertThat(shown(reminder).get("requireInteraction").asBoolean()).isTrue();
    }

    //HAS-430: the smog has a tag of its own - its end replaces the warning of the same sensor, silently
    @Test
    void should_replace_the_smog_warning_silently_with_its_end() {
        final HouseholdNotification warning = HouseholdNotification.builder()
            .event(HouseholdEvent.SMOG_WARNING).subject("Air quality sensor").deviceId(145L)
            .occurredAt(LocalDateTime.of(2026, 11, 12, 18, 20)).reminder(0).pm10(112).pm25(78).build();
        final HouseholdNotification over = HouseholdNotification.builder()
            .event(HouseholdEvent.SMOG_OVER).subject("Air quality sensor").deviceId(145L)
            .occurredAt(LocalDateTime.of(2026, 11, 12, 21, 40)).reminder(0).pm10(35).pm25(20).build();

        assertThat(shown(warning).get("tag").asString()).isEqualTo("smog-145");
        assertThat(shown(warning).get("renotify").asBoolean()).isTrue();
        assertThat(shown(warning).get("requireInteraction").asBoolean()).isTrue();
        assertThat(shown(over).get("tag").asString()).isEqualTo("smog-145");
        assertThat(shown(over).get("renotify").asBoolean()).isFalse();
        assertThat(shown(over).get("requireInteraction").asBoolean()).isFalse();
    }

    //database-service reads at most 20 names at once
    @Test
    void should_ask_for_the_subscriptions_of_a_large_household_in_turns() {
        final List<String> members = IntStream.rangeClosed(1, 21).mapToObj(i -> "Member" + i).toList();
        when(presentMembers.present()).thenReturn(Mono.just(members));
        when(subscriptions.ofMembers(members.subList(0, 20))).thenReturn(Mono.just(List.of(subscription(APPLE))));
        when(subscriptions.ofMembers(members.subList(20, 21))).thenReturn(Mono.just(List.of(subscription(GOOGLE))));
        when(sender.send(any(), any(), any())).thenReturn(Mono.just(WebPushSender.Outcome.DELIVERED));

        sut.deliver(FINISHED, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        verify(sender, times(2)).send(any(), any(), any());
    }

    private JsonNode shown(final HouseholdNotification notification) {
        return jsonMapper.readTree(PushPayload.of(notification, HouseholdMessages.of(notification), jsonMapper)).get("notification");
    }

    private static PushSubscription subscription(final String endpoint) {
        return PushSubscription.builder()
            .endpoint(endpoint)
            .keys(PushSubscriptionKeys.builder().p256dh("BAAA").auth("AAAA").build())
            .build();
    }
}
