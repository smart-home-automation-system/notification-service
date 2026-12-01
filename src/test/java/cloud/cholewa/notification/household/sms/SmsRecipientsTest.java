package cloud.cholewa.notification.household.sms;

import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient.Member;
import cloud.cholewa.notification.household.members.PresentMembersClient;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SmsRecipientsTest {

    private static final List<Member> REGISTRY = List.of(
        new Member("Ola", "+48500000001", true, "resident"),
        new Member("Jan", "+48500000002", true, "admin"),
        new Member("Ewa", "+48500000003", false, "resident"),
        new Member("Bez", null, true, "resident"),
        new Member("Daleko", "+48500000005", true, "admin"));

    @Test
    void should_text_the_members_at_home_who_are_switched_on_and_have_a_phone_whatever_the_case() {
        assertThat(SmsRecipients.recipientsOf(List.of("ola", "JAN", "Ewa", "Bez", "Nieznany"), REGISTRY))
            .extracting(SmsRecipients.Recipient::name)
            .containsExactly("Ola", "Jan");
    }

    // the smoke test texts the owner, at home or not, never every member
    @Test
    void should_name_the_administrators_with_a_phone_for_the_smoke_test() {
        assertThat(SmsRecipients.administratorsOf(REGISTRY))
            .extracting(SmsRecipients.Recipient::name)
            .containsExactly("Jan", "Daleko");
    }

    @Test
    void should_never_print_a_number() {
        assertThat(new SmsRecipients.Recipient("Ola", "+48500000001")).hasToString("Recipient[Ola]");
    }

    // the SMS and the footer of Discord ask for one message at the same moment
    @Test
    void should_ask_the_two_services_once_for_the_reads_of_one_minute() {
        final AtomicInteger asked = new AtomicInteger();
        final PresentMembersClient present = mock(PresentMembersClient.class);
        final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
        when(present.present()).thenReturn(Mono.fromCallable(() -> {
            asked.incrementAndGet();
            return List.of("Ola");
        }));
        when(registry.members()).thenReturn(Mono.just(REGISTRY));
        final SmsRecipients sut = new SmsRecipients(present, registry, List.of(), List.of());

        sut.recipients().as(StepVerifier::create).expectNextCount(1).verifyComplete();
        sut.recipients().as(StepVerifier::create).expectNextCount(1).verifyComplete();

        assertThat(asked).hasValue(1);
    }

    // HAS-472: the alarm of a garage gate goes to the members named for it, at home or not, switched on with a phone -
    // presence-service is not asked; every other message to who is at home
    @Test
    void should_text_a_garage_alarm_to_the_members_named_for_it_at_home_or_not() {
        final PresentMembersClient present = mock(PresentMembersClient.class);
        final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
        when(present.present()).thenReturn(Mono.just(List.of("Ola")));
        when(registry.members()).thenReturn(Mono.just(REGISTRY));
        final SmsRecipients sut = new SmsRecipients(present, registry, List.of(" daleko", "EWA", "Bez", "Nieznany"), List.of("Ola"));

        sut.of(notification(HouseholdEvent.GARAGE_GATE_OPEN_COLD)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).extracting(SmsRecipients.Recipient::name).containsExactly("Daleko"))
            .verifyComplete();
        sut.of(notification(HouseholdEvent.APPLIANCE_FINISHED)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).extracting(SmsRecipients.Recipient::name).containsExactly("Ola"))
            .verifyComplete();
    }

    // HAS-462: a fire alarm goes to every member switched on with a phone, at home or not - presence-service is not
    // asked, and the alarm is never answered from the cached list of who is at home
    @Test
    void should_text_a_fire_alarm_to_every_member_with_a_phone_at_home_or_not() {
        final PresentMembersClient present = mock(PresentMembersClient.class);
        final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
        when(registry.members()).thenReturn(Mono.just(REGISTRY));
        final SmsRecipients sut = new SmsRecipients(present, registry, List.of("Daleko"), List.of("Ola"));

        sut.of(notification(HouseholdEvent.FIRE_ALARM)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).extracting(SmsRecipients.Recipient::name)
                .containsExactly("Ola", "Jan", "Daleko"))
            .verifyComplete();
        sut.of(notification(HouseholdEvent.FIRE_ALARM_OVER)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).hasSize(3))
            .verifyComplete();
        verifyNoInteractions(present);
    }

    // HAS-546: the alarm of a room opening goes to the members named for it, at home or not, switched on with a phone -
    // presence-service is not asked, and the garage list is not the room opening list; the end goes to nobody named
    @Test
    void should_text_a_room_opening_alarm_to_the_members_named_for_it_at_home_or_not() {
        final PresentMembersClient present = mock(PresentMembersClient.class);
        final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
        when(registry.members()).thenReturn(Mono.just(REGISTRY));
        final SmsRecipients sut = new SmsRecipients(present, registry, List.of("Jan"), List.of("DALEKO ", "ewa", "Bez", " "));

        sut.of(notification(HouseholdEvent.ROOM_OPENING_OPEN_COLD)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).extracting(SmsRecipients.Recipient::name).containsExactly("Daleko"))
            .verifyComplete();
        sut.of(notification(HouseholdEvent.GARAGE_GATE_OPEN_COLD)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).extracting(SmsRecipients.Recipient::name).containsExactly("Jan"))
            .verifyComplete();
        verifyNoInteractions(present);
    }

    // HAS-551: the alarm of the driveway gate goes to the members named for a garage alarm, at home or not, switched on
    // with a phone - presence-service is not asked, and the room opening list is not used; the end goes to who is at home
    // (it is never texted - HouseholdMessages.isTexted)
    @Test
    void should_text_the_driveway_gate_alarm_to_the_members_named_for_a_garage_alarm_at_home_or_not() {
        final PresentMembersClient present = mock(PresentMembersClient.class);
        final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
        when(registry.members()).thenReturn(Mono.just(REGISTRY));
        final SmsRecipients sut = new SmsRecipients(present, registry, List.of("DALEKO ", "ewa", "Bez"), List.of("Jan"));

        sut.of(notification(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).extracting(SmsRecipients.Recipient::name).containsExactly("Daleko"))
            .verifyComplete();
        verifyNoInteractions(present);
    }

    // none named is nobody to text, never the members at home instead
    @Test
    void should_text_nobody_of_a_room_opening_alarm_when_none_is_named() {
        final PresentMembersClient present = mock(PresentMembersClient.class);
        final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
        when(registry.members()).thenReturn(Mono.just(REGISTRY));
        final SmsRecipients sut = new SmsRecipients(present, registry, List.of("Jan"), List.of());

        sut.of(notification(HouseholdEvent.ROOM_OPENING_OPEN_COLD)).as(StepVerifier::create)
            .assertNext(found -> assertThat(found).isEmpty())
            .verifyComplete();
        verifyNoInteractions(present);
    }

    private static HouseholdNotification notification(final HouseholdEvent event) {
        return HouseholdNotification.builder().event(event).subject("Kate").deviceId(148L)
            .occurredAt(LocalDateTime.of(2026, 11, 18, 19, 0)).reminder(0).build();
    }

    // never kept: the next message asks again
    @Test
    void should_not_keep_a_failed_read() {
        final AtomicInteger asked = new AtomicInteger();
        final PresentMembersClient present = mock(PresentMembersClient.class);
        final HouseholdRegistryClient registry = mock(HouseholdRegistryClient.class);
        when(present.present()).thenReturn(Mono.defer(() -> asked.incrementAndGet() == 1
            ? Mono.error(new IllegalStateException("presence-service answered 503"))
            : Mono.just(List.of("Ola"))));
        when(registry.members()).thenReturn(Mono.just(REGISTRY));
        final SmsRecipients sut = new SmsRecipients(present, registry, List.of(), List.of());

        sut.recipients().as(StepVerifier::create).expectErrorMessage("presence-service answered 503").verify();
        sut.recipients().as(StepVerifier::create)
            .assertNext(found -> assertThat(found).extracting(SmsRecipients.Recipient::name).containsExactly("Ola"))
            .verifyComplete();
    }
}
