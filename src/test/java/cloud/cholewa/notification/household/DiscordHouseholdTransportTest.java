package cloud.cholewa.notification.household;

import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.notification.discord.skippy.service.DiscordBotService;
import cloud.cholewa.notification.household.sms.SmsRecipients;
import discord4j.rest.http.client.ClientException;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DiscordHouseholdTransportTest {

    private static final HouseholdNotification NOTIFICATION = HouseholdNotification.builder()
        .event(HouseholdEvent.APPLIANCE_FINISHED).subject("Zmywarka").deviceId(64L)
        .occurredAt(LocalDateTime.of(2026, 10, 24, 19, 5)).reminder(0).build();
    private static final HouseholdMessage MESSAGE = HouseholdMessages.of(NOTIFICATION);

    @Mock
    private DiscordBotService discordBotService;

    @Mock
    private ObjectProvider<SmsRecipients> smsRecipients;

    private DiscordHouseholdTransport sut;

    @BeforeEach
    void setUp() {
        sut = new DiscordHouseholdTransport(discordBotService, smsRecipients);
    }

    @Test
    void should_be_named_discord_in_the_log() {
        assertThat(sut.name()).isEqualTo("discord");
    }

    @Test
    void should_post_the_message_to_the_household_channel() {
        when(discordBotService.sendHouseholdMessage(any(), eq(MESSAGE))).thenReturn(Mono.empty());

        sut.deliver(NOTIFICATION, MESSAGE).as(StepVerifier::create).verifyComplete();

        verify(discordBotService).sendHouseholdMessage(any(), eq(MESSAGE));
    }

    //what another attempt cannot change is not retried - a refusal (4xx) once, then the error
    @Test
    void should_signal_a_refusal_without_retrying_it() {
        final ClientException forbidden = mock(ClientException.class);
        when(forbidden.getStatus()).thenReturn(HttpResponseStatus.FORBIDDEN);
        final AtomicInteger attempts = new AtomicInteger();
        when(discordBotService.sendHouseholdMessage(any(), eq(MESSAGE)))
            .thenReturn(Mono.defer(() -> {
                attempts.incrementAndGet();
                return Mono.error(forbidden);
            }));

        sut.deliver(NOTIFICATION, MESSAGE).as(StepVerifier::create).verifyErrorMatches(forbidden::equals);

        assertThat(attempts).hasValue(1);
    }

    // HAS-275: the footer names who the SMS of the message goes to
    @Test
    void should_name_in_the_footer_the_members_the_sms_goes_to() {
        final SmsRecipients sms = mock(SmsRecipients.class);
        when(smsRecipients.getIfAvailable()).thenReturn(sms);
        when(sms.of(any())).thenReturn(Mono.just(List.of(
            new SmsRecipients.Recipient("Ola", "+48500000001"), new SmsRecipients.Recipient("Jan", "+48500000002"))));
        final HouseholdMessage texted = MESSAGE.withFooter("SMS: Ola, Jan");
        when(discordBotService.sendHouseholdMessage(any(), eq(texted))).thenReturn(Mono.empty());

        sut.deliver(NOTIFICATION, MESSAGE).as(StepVerifier::create).verifyComplete();

        verify(discordBotService).sendHouseholdMessage(any(), eq(texted));
        assertThat(texted.footer()).isEqualTo(MESSAGE.footer() + " · SMS: Ola, Jan");
    }

    //HAS-430: the smog is never texted, so its footer names nobody - the recipients are not even asked
    @Test
    void should_name_nobody_in_the_footer_of_the_smog() {
        final HouseholdNotification smog = HouseholdNotification.builder()
            .event(HouseholdEvent.SMOG_WARNING).subject("Air quality sensor").deviceId(145L)
            .occurredAt(LocalDateTime.of(2026, 11, 12, 18, 20)).reminder(0).pm10(112).pm25(78).build();
        final HouseholdMessage message = HouseholdMessages.of(smog);
        when(discordBotService.sendHouseholdMessage(any(), eq(message))).thenReturn(Mono.empty());

        sut.deliver(smog, message).as(StepVerifier::create).verifyComplete();

        verify(discordBotService).sendHouseholdMessage(any(), eq(message));
        verifyNoInteractions(smsRecipients);
    }

    //HAS-451: the doorbell goes to the channel of the event with the message as it is - never texted, so nobody is asked
    @Test
    void should_post_the_doorbell_as_it_is_without_asking_for_recipients() {
        final HouseholdNotification ring = HouseholdNotification.builder()
            .event(HouseholdEvent.DOORBELL_RINGING).subject("Intercom").deviceId(146L)
            .occurredAt(LocalDateTime.of(2026, 11, 18, 8, 22)).reminder(0).build();
        final HouseholdMessage message = HouseholdMessages.of(ring);
        when(discordBotService.sendHouseholdMessage(ring, message)).thenReturn(Mono.empty());

        sut.deliver(ring, message).as(StepVerifier::create).verifyComplete();

        verify(discordBotService).sendHouseholdMessage(ring, message);
        verifyNoInteractions(smsRecipients);
    }

    //HAS-551: the first message of the driveway gate alarm names the members texted for it; a repeat and the end are never
    //texted, so they go as they are and nobody is asked
    @Test
    void should_name_in_the_footer_only_the_members_texted_the_first_driveway_gate_alarm() {
        final HouseholdNotification open = driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 0);
        final HouseholdNotification repeat = driveway(HouseholdEvent.DRIVEWAY_GATE_OPEN_LONG, 1);
        final HouseholdNotification closed = driveway(HouseholdEvent.DRIVEWAY_GATE_CLOSED, 0);
        final SmsRecipients sms = mock(SmsRecipients.class);
        when(smsRecipients.getIfAvailable()).thenReturn(sms);
        when(sms.of(open)).thenReturn(Mono.just(List.of(new SmsRecipients.Recipient("Jan", "+48500000002"))));
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        sut.deliver(open, HouseholdMessages.of(open)).as(StepVerifier::create).verifyComplete();
        sut.deliver(repeat, HouseholdMessages.of(repeat)).as(StepVerifier::create).verifyComplete();
        sut.deliver(closed, HouseholdMessages.of(closed)).as(StepVerifier::create).verifyComplete();

        verify(discordBotService).sendHouseholdMessage(open, HouseholdMessages.of(open).withFooter("SMS: Jan"));
        verify(discordBotService).sendHouseholdMessage(repeat, HouseholdMessages.of(repeat));
        verify(discordBotService).sendHouseholdMessage(closed, HouseholdMessages.of(closed));
        verify(sms, times(1)).of(any());
    }

    private static HouseholdNotification driveway(final HouseholdEvent event, final int reminder) {
        return HouseholdNotification.builder()
            .event(event).subject("Driveway gate").deviceId(147L)
            .occurredAt(LocalDateTime.of(2026, 12, 1, 19, 15)).reminder(reminder)
            .openSince(LocalDateTime.of(2026, 12, 1, 19, 0)).build();
    }

    // the message never waits for the read nor fails because of it
    @Test
    void should_leave_the_footer_as_it_is_when_nobody_is_texted_or_the_read_fails() {
        final SmsRecipients sms = mock(SmsRecipients.class);
        when(smsRecipients.getIfAvailable()).thenReturn(sms);
        when(sms.of(any())).thenReturn(Mono.just(List.of()), Mono.error(new IllegalStateException("presence-service answered 503")));
        when(discordBotService.sendHouseholdMessage(any(), eq(MESSAGE))).thenReturn(Mono.empty());

        sut.deliver(NOTIFICATION, MESSAGE).as(StepVerifier::create).verifyComplete();
        sut.deliver(NOTIFICATION, MESSAGE).as(StepVerifier::create).verifyComplete();

        verify(discordBotService, times(2)).sendHouseholdMessage(any(), eq(MESSAGE));
    }
}
