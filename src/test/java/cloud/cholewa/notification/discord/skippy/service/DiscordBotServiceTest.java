package cloud.cholewa.notification.discord.skippy.service;

import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.notification.discord.skippy.config.DiscordBotConfig;
import cloud.cholewa.notification.household.HouseholdMessage;
import cloud.cholewa.notification.model.NotificationLevel;
import discord4j.common.util.Snowflake;
import discord4j.core.DiscordClient;
import discord4j.discordjson.json.EmbedData;
import discord4j.discordjson.json.MessageCreateRequest;
import discord4j.discordjson.json.MessageData;
import discord4j.rest.entity.RestChannel;
import discord4j.rest.http.client.ClientException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.Exceptions;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DiscordBotServiceTest {

    private static final String MESSAGE = "test message";
    private static final String CHANNEL_ID = "1466923100024344650";
    private static final String HOUSEHOLD_CHANNEL_ID = "1563484304913203332";
    private static final String INTERCOM_CHANNEL_ID = "1563484304913209999";
    private static final HouseholdNotification FINISHED = HouseholdNotification.builder()
        .event(HouseholdEvent.APPLIANCE_FINISHED).subject("Zmywarka").deviceId(64L)
        .occurredAt(LocalDateTime.of(2026, 10, 24, 19, 40)).reminder(0).build();

    @Mock
    private DiscordClient skippy;

    @Mock
    private RestChannel restChannel;

    @Captor
    private ArgumentCaptor<MessageCreateRequest> requestCaptor;

    private DiscordBotService discordBotService;

    @BeforeEach
    void setUp() {
        discordBotService = new DiscordBotService(skippy, new DiscordBotConfig("token", CHANNEL_ID, HOUSEHOLD_CHANNEL_ID,
            INTERCOM_CHANNEL_ID));
    }

    @Test
    void should_send_one_embed_with_the_level_as_title_and_the_text_inside() {
        discordAccepts();

        discordBotService.sendMessage(NotificationLevel.ERROR, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        final MessageCreateRequest request = sentRequest();
        final EmbedData embed = request.embeds().get().getFirst();

        assertThat(request.embeds().get()).hasSize(1);
        assertThat(embed.title().get()).isEqualTo("ERROR");
        assertThat(embed.description().get()).isEqualTo(MESSAGE);
        assertThat(embed.color().get()).isEqualTo(0xE74C3C);
        //the text is not repeated outside the embed
        assertThat(request.content().isAbsent()).isTrue();
    }

    //thrown while the request is built, before discord4j returns anything to subscribe to
    @Test
    void should_signal_a_failure_to_build_the_request_instead_of_throwing_it() {
        discordBotService.sendMessage(NotificationLevel.ERROR, null)
            .as(StepVerifier::create)
            .verifyError(NullPointerException.class);
    }

    //a title alone would say that something happened and not what
    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\n"})
    void should_send_a_placeholder_for_blank_text(final String blank) {
        discordAccepts();

        discordBotService.sendMessage(NotificationLevel.INFO, blank).as(StepVerifier::create).verifyComplete();

        assertThat(description()).isEqualTo(DiscordBotService.EMPTY_MESSAGE);
    }

    @ParameterizedTest
    @CsvSource({"ERROR, 15158332", "WARN, 15844367", "INFO, 3066993"})
    void should_color_the_embed_by_level(final NotificationLevel level, final int color) {
        discordAccepts();

        discordBotService.sendMessage(level, MESSAGE).as(StepVerifier::create).verifyComplete();

        final EmbedData badge = sentRequest().embeds().get().getFirst();
        assertThat(badge.title().get()).isEqualTo(level.name());
        assertThat(badge.color().get()).isEqualTo(color);
    }

    //Discord answers 400 for a longer description, and a 400 is not retried
    @Test
    void should_cut_message_longer_than_discord_accepts() {
        discordAccepts();

        discordBotService.sendMessage(NotificationLevel.INFO, "x".repeat(5000))
            .as(StepVerifier::create)
            .verifyComplete();

        assertThat(description()).hasSizeLessThanOrEqualTo(DiscordBotService.MAX_DESCRIPTION_LENGTH).endsWith("…");
    }

    //half of an emoji at the cut would be refused like a message that is too long
    @Test
    void should_not_cut_through_a_surrogate_pair() {
        discordAccepts();

        //an odd number of leading characters puts every emoji across an even/odd boundary
        discordBotService.sendMessage(NotificationLevel.INFO, "x" + "🔥".repeat(2500))
            .as(StepVerifier::create)
            .verifyComplete();

        final String content = description();
        final String withoutMarker = content.substring(0, content.length() - 1);

        assertThat(content).hasSizeLessThanOrEqualTo(DiscordBotService.MAX_DESCRIPTION_LENGTH);
        assertThat(Character.isHighSurrogate(withoutMarker.charAt(withoutMarker.length() - 1))).isFalse();
    }

    @Test
    void should_keep_message_of_exactly_the_limit() {
        final String message = "x".repeat(DiscordBotService.MAX_DESCRIPTION_LENGTH);
        discordAccepts();

        discordBotService.sendMessage(NotificationLevel.INFO, message).as(StepVerifier::create).verifyComplete();

        assertThat(description()).isEqualTo(message);
    }

    //listing them makes discord4j decode every channel of the server, and one it cannot decode
    //fails the delivery - which is how 0.3.0 delivered nothing; login() leaves a session open
    @Test
    void should_neither_list_guilds_nor_open_a_gateway_session() {
        discordAccepts();

        discordBotService.sendMessage(NotificationLevel.ERROR, MESSAGE)
            .as(StepVerifier::create)
            .verifyComplete();

        verify(skippy, never()).getGuilds();
        verify(skippy, never()).login();
    }

    @Test
    void should_fail_when_discord_refuses_the_message() {
        final ClientException forbidden = mock(ClientException.class);

        when(skippy.getChannelById(Snowflake.of(CHANNEL_ID))).thenReturn(restChannel);
        when(restChannel.createMessage(any(MessageCreateRequest.class))).thenReturn(Mono.error(forbidden));

        discordBotService.sendMessage(NotificationLevel.ERROR, MESSAGE)
            .as(StepVerifier::create)
            .verifyErrorMatches(forbidden::equals);
    }

    //so that the caller sees Discord's answer, and /skippy answers 502 instead of the default 500
    @Test
    void should_signal_the_discord_answer_when_its_own_retries_are_exhausted() {
        final ClientException unavailable = mock(ClientException.class);

        when(skippy.getChannelById(Snowflake.of(CHANNEL_ID))).thenReturn(restChannel);
        when(restChannel.createMessage(any(MessageCreateRequest.class)))
            .thenReturn(Mono.error(Exceptions.retryExhausted("Retries exhausted: 10/10", unavailable)));

        discordBotService.sendMessage(NotificationLevel.ERROR, MESSAGE)
            .as(StepVerifier::create)
            .verifyErrorMatches(unavailable::equals);
    }

    @Test
    void should_refuse_channel_id_that_is_not_a_number() {
        final DiscordBotConfig config = new DiscordBotConfig("token", "alerts", HOUSEHOLD_CHANNEL_ID, INTERCOM_CHANNEL_ID);

        assertThatThrownBy(() -> new DiscordBotService(skippy, config))
            .isInstanceOf(NumberFormatException.class);
    }

    //the household channel (HAS-274): the device as the title, the Polish text inside, the time of
    //the house in the footer, the color of the event - and never the alerts channel
    @Test
    void should_send_a_household_message_to_the_household_channel_as_one_embed() {
        when(skippy.getChannelById(Snowflake.of(HOUSEHOLD_CHANNEL_ID))).thenReturn(restChannel);
        when(restChannel.createMessage(any(MessageCreateRequest.class))).thenReturn(Mono.just(mock(MessageData.class)));

        discordBotService.sendHouseholdMessage(FINISHED, new HouseholdMessage(
                "Zmywarka", "Zmywarka skończyła pracę - czas ją opróżnić.", "24.10.2026 19:40", 0xF39C12))
            .as(StepVerifier::create)
            .verifyComplete();

        final EmbedData embed = sentRequest().embeds().get().getFirst();
        assertThat(embed.title().get()).isEqualTo("Zmywarka");
        assertThat(embed.description().get()).isEqualTo("Zmywarka skończyła pracę - czas ją opróżnić.");
        assertThat(embed.footer().get().text()).isEqualTo("24.10.2026 19:40");
        assertThat(embed.color().get()).isEqualTo(0xF39C12);
        assertThat(sentRequest().content().isAbsent()).isTrue();
        verify(skippy, never()).getChannelById(Snowflake.of(CHANNEL_ID));
    }

    //HAS-451: the doorbell and the gate on the intercom channel - never the household one, never the alerts
    @Test
    void should_send_the_intercom_to_the_intercom_channel() {
        when(skippy.getChannelById(Snowflake.of(INTERCOM_CHANNEL_ID))).thenReturn(restChannel);
        when(restChannel.createMessage(any(MessageCreateRequest.class))).thenReturn(Mono.just(mock(MessageData.class)));
        final HouseholdNotification ring = HouseholdNotification.builder()
            .event(HouseholdEvent.DOORBELL_RINGING).subject("Intercom").deviceId(146L)
            .occurredAt(LocalDateTime.of(2026, 11, 18, 8, 22)).reminder(0).build();

        discordBotService.sendHouseholdMessage(ring, new HouseholdMessage("Domofon", "Ktoś dzwoni do bramy.",
                "18.11.2026 08:22", 0x3498DB))
            .as(StepVerifier::create)
            .verifyComplete();

        assertThat(sentRequest().embeds().get().getFirst().title().get()).isEqualTo("Domofon");
        verify(skippy, never()).getChannelById(Snowflake.of(HOUSEHOLD_CHANNEL_ID));
        verify(skippy, never()).getChannelById(Snowflake.of(CHANNEL_ID));
    }

    //HAS-636: the rain is told to the administrators alone - on the technical channel, never the household one nor the
    //intercom
    @ParameterizedTest
    @EnumSource(value = HouseholdEvent.class, names = {"RAIN_STARTED", "RAIN_OVER", "ROOM_OPENING_OPEN_RAIN"})
    void should_send_the_rain_to_the_technical_channel(final HouseholdEvent event) {
        discordAccepts();
        final HouseholdNotification rain = HouseholdNotification.builder()
            .event(event).subject("Weather station").deviceId(76L)
            .occurredAt(LocalDateTime.of(2026, 12, 24, 13, 5)).reminder(0).build();

        discordBotService.sendHouseholdMessage(rain, new HouseholdMessage("Deszcz", "Zaczęło padać o 13:05.",
                "24.12.2026 13:05", 0x3498DB))
            .as(StepVerifier::create)
            .verifyComplete();

        final EmbedData embed = sentRequest().embeds().get().getFirst();
        assertThat(embed.title().get()).isEqualTo("Deszcz");
        assertThat(embed.description().get()).isEqualTo("Zaczęło padać o 13:05.");
        verify(skippy, never()).getChannelById(Snowflake.of(HOUSEHOLD_CHANNEL_ID));
        verify(skippy, never()).getChannelById(Snowflake.of(INTERCOM_CHANNEL_ID));
    }

    @Test
    void should_signal_a_refusal_of_a_household_message() {
        final ClientException forbidden = mock(ClientException.class);
        when(skippy.getChannelById(Snowflake.of(HOUSEHOLD_CHANNEL_ID))).thenReturn(restChannel);
        when(restChannel.createMessage(any(MessageCreateRequest.class))).thenReturn(Mono.error(forbidden));

        discordBotService.sendHouseholdMessage(FINISHED, new HouseholdMessage("Zmywarka", "text", "24.10.2026 19:40", 1))
            .as(StepVerifier::create)
            .verifyErrorMatches(forbidden::equals);
    }

    @Test
    void should_refuse_a_household_channel_id_that_is_not_a_number() {
        final DiscordBotConfig config = new DiscordBotConfig("token", CHANNEL_ID, "household", INTERCOM_CHANNEL_ID);

        assertThatThrownBy(() -> new DiscordBotService(skippy, config))
            .isInstanceOf(NumberFormatException.class);
    }

    private void discordAccepts() {
        when(skippy.getChannelById(Snowflake.of(CHANNEL_ID))).thenReturn(restChannel);
        when(restChannel.createMessage(any(MessageCreateRequest.class)))
            .thenReturn(Mono.just(mock(MessageData.class)));
    }

    private String description() {
        return sentRequest().embeds().get().getFirst().description().get();
    }

    private MessageCreateRequest sentRequest() {
        verify(restChannel).createMessage(requestCaptor.capture());
        return requestCaptor.getValue();
    }
}
