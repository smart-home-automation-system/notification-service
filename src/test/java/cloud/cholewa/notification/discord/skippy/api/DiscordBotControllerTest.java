package cloud.cholewa.notification.discord.skippy.api;

import cloud.cholewa.home.model.GateOpenSource;
import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.notification.discord.skippy.service.DiscordBotService;
import cloud.cholewa.notification.household.HouseholdMessage;
import cloud.cholewa.notification.model.NotificationLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//without it a run from the IDE has no test profile, and discord.bot.skippy.alerts-channel-id has no
//value outside that document
@ActiveProfiles("test")
@WebFluxTest(DiscordBotController.class)
class DiscordBotControllerTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private DiscordBotService discordBotService;

    @Test
    void should_process_discord_message() {
        when(discordBotService.sendMessage(NotificationLevel.INFO, "test message")).thenReturn(Mono.empty());

        webTestClient.get()
            .uri(uriBuilder -> uriBuilder.path("/skippy")
                .queryParam("message", "test message")
                .build()
            )
            .exchange()
            .expectStatus().isOk();

        verify(discordBotService).sendMessage(NotificationLevel.INFO, "test message");
    }

    @Test
    void should_send_message_with_the_requested_level() {
        when(discordBotService.sendMessage(NotificationLevel.ERROR, "test message")).thenReturn(Mono.empty());

        webTestClient.get()
            .uri(uriBuilder -> uriBuilder.path("/skippy")
                .queryParam("message", "test message")
                .queryParam("level", "error")
                .build()
            )
            .exchange()
            .expectStatus().isOk();

        verify(discordBotService).sendMessage(NotificationLevel.ERROR, "test message");
    }

    //the smoke test of the household channel (HAS-274): worded as the queue words it, Discord only
    @Test
    void should_post_a_household_test_message_to_the_household_channel() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get()
            .uri(uriBuilder -> uriBuilder.path("/skippy")
                .queryParam("category", "household")
                .queryParam("event", "appliance reminder")
                .queryParam("subject", "Pralka")
                .queryParam("reminder", 2)
                .build())
            .exchange()
            .expectStatus().isOk();

        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService).sendHouseholdMessage(any(), sent.capture());
        assertThat(sent.getValue().title()).isEqualTo("Pralka");
        assertThat(sent.getValue().text()).isEqualTo("Pralka wciąż czeka na opróżnienie (przypomnienie 2).");
        verify(discordBotService, never()).sendMessage(any(), any());
    }

    //HAS-347: who acknowledged it, as the payload of appliance-service carries it
    @Test
    void should_name_who_acknowledged_in_a_household_test_message() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get()
            .uri("/skippy?category=household&event=appliance acknowledged&subject=Dryer&reminder=1&member=Anna")
            .exchange()
            .expectStatus().isOk();

        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService).sendHouseholdMessage(any(), sent.capture());
        assertThat(sent.getValue().text()).isEqualTo("Suszarka opróżniona - potwierdza Anna. Dziękujemy!");
    }

    //HAS-481, HAS-498: a gate opened from a wall panel, on the intercom channel in its words; an unknown source refused
    @Test
    void should_word_a_gate_opened_from_the_panel_and_refuse_an_unknown_source() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get().uri("/skippy?category=household&event=gate opened&subject=Gate&source=panel").exchange()
            .expectStatus().isOk();
        webTestClient.get().uri("/skippy?category=household&event=gate opened&source=window").exchange()
            .expectStatus().isBadRequest();

        final ArgumentCaptor<HouseholdNotification> notification = ArgumentCaptor.forClass(HouseholdNotification.class);
        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService).sendHouseholdMessage(notification.capture(), sent.capture());
        assertThat(notification.getValue().getSource()).isEqualTo(GateOpenSource.PANEL);
        assertThat(sent.getValue().text()).isEqualTo("Brama otwarta z panelu ściennego.");
    }

    //HAS-522: the three samples of load shedding, of the SOLAX with its loads, on the household channel
    @Test
    void should_post_the_three_samples_of_load_shedding() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get().uri("/skippy?category=household&event=load shedding started").exchange()
            .expectStatus().isOk();
        webTestClient.get().uri("/skippy?category=household&event=load shedding device running").exchange()
            .expectStatus().isOk();
        webTestClient.get().uri("/skippy?category=household&event=load shedding over").exchange()
            .expectStatus().isOk();

        final ArgumentCaptor<HouseholdNotification> notification = ArgumentCaptor.forClass(HouseholdNotification.class);
        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService, times(3)).sendHouseholdMessage(notification.capture(), sent.capture());
        assertThat(notification.getAllValues()).extracting(HouseholdNotification::getEvent).containsExactly(
            HouseholdEvent.LOAD_SHEDDING_STARTED, HouseholdEvent.LOAD_SHEDDING_DEVICE_RUNNING,
            HouseholdEvent.LOAD_SHEDDING_OVER);
        assertThat(notification.getAllValues()).extracting(HouseholdNotification::getSubject).containsOnly("SOLAX");
        assertThat(sent.getAllValues()).extracting(HouseholdMessage::text).containsExactly(
            "Brak prądu z sieci - dom działa na baterii. Nie używaj płyty indukcyjnej ani piekarnika."
                + " Wyłączone: Czajnik, Pralka.",
            "Wciąż pracuje: Zmywarka. Zatrzymaj je, jeśli możesz - zostanie wyłączone, gdy skończy pracę.",
            "Urządzenia znów włączone: Czajnik, Pralka, Zmywarka.");
    }

    //HAS-566: the sample of a load cut after its work - the dishwasher of the SOLAX, on the household channel
    @Test
    void should_post_the_sample_of_a_load_cut_after_its_work() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get().uri("/skippy?category=household&event=load shedding device cut").exchange()
            .expectStatus().isOk();

        final ArgumentCaptor<HouseholdNotification> notification = ArgumentCaptor.forClass(HouseholdNotification.class);
        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService).sendHouseholdMessage(notification.capture(), sent.capture());
        assertThat(notification.getValue().getEvent()).isEqualTo(HouseholdEvent.LOAD_SHEDDING_DEVICE_CUT);
        assertThat(notification.getValue().getSubject()).isEqualTo("SOLAX");
        assertThat(sent.getValue().title()).isEqualTo("Praca na baterii");
        assertThat(sent.getValue().text()).isEqualTo("Wyłączone po zakończeniu pracy: Zmywarka.");
    }

    //what the real path never texts - a load cut after its work, the end of load shedding (HAS-522, HAS-566), the
    //sauna (HAS-590), the rain (HAS-636) - so its sample is refused with sms=true
    @ParameterizedTest
    @ValueSource(strings = {
        "load shedding device cut", "load shedding over", "sauna started", "sauna ready", "sauna heating stalled",
        "rain started", "rain over", "room opening open rain"})
    void should_refuse_to_text_a_sample_the_real_path_never_texts(final String event) {
        webTestClient.get().uri("/skippy?category=household&event=" + event + "&sms=true").exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(discordBotService);
    }

    //HAS-590: the samples of the sauna - its cabin and temperature, on the household channel
    @Test
    void should_post_the_samples_of_the_sauna() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get().uri("/skippy?category=household&event=sauna started").exchange().expectStatus().isOk();
        webTestClient.get().uri("/skippy?category=household&event=sauna ready").exchange().expectStatus().isOk();
        webTestClient.get().uri("/skippy?category=household&event=sauna heating stalled").exchange().expectStatus().isOk();

        final ArgumentCaptor<HouseholdNotification> notification = ArgumentCaptor.forClass(HouseholdNotification.class);
        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService, times(3)).sendHouseholdMessage(notification.capture(), sent.capture());
        assertThat(notification.getAllValues()).extracting(HouseholdNotification::getEvent).containsExactly(
            HouseholdEvent.SAUNA_STARTED, HouseholdEvent.SAUNA_READY, HouseholdEvent.SAUNA_HEATING_STALLED);
        assertThat(notification.getAllValues()).extracting(HouseholdNotification::getRoom).containsOnly(RoomName.SAUNA);
        assertThat(sent.getAllValues()).extracting(HouseholdMessage::text).containsExactly(
            "Sauna rozpalona - w kabinie 32,5 °C.",
            "Sauna gotowa - w kabinie 72,0 °C.",
            "Sauna się nie nagrzewa (w kabinie 41,0 °C) - dołóż do pieca albo sprawdź drzwi.");
    }

    //HAS-636: the samples of the rain, each as weather-service publishes one
    @Test
    void should_post_the_samples_of_the_rain() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get().uri("/skippy?category=household&event=rain started").exchange().expectStatus().isOk();
        webTestClient.get().uri("/skippy?category=household&event=rain over").exchange().expectStatus().isOk();
        webTestClient.get().uri("/skippy?category=household&event=room opening open rain").exchange().expectStatus().isOk();

        final ArgumentCaptor<HouseholdNotification> notification = ArgumentCaptor.forClass(HouseholdNotification.class);
        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService, times(3)).sendHouseholdMessage(notification.capture(), sent.capture());
        assertThat(notification.getAllValues()).extracting(HouseholdNotification::getEvent).containsExactly(
            HouseholdEvent.RAIN_STARTED, HouseholdEvent.RAIN_OVER, HouseholdEvent.ROOM_OPENING_OPEN_RAIN);
        assertThat(sent.getAllValues()).extracting(HouseholdMessage::title)
            .containsExactly("Deszcz", "Deszcz", "Okno: salon");
        assertThat(sent.getAllValues().get(0).text())
            .startsWith("Zaczęło padać o ").endsWith(" Otwarte: okno główne (sypialnia), okno lewe (kino).");
        assertThat(sent.getAllValues().get(1).text())
            .startsWith("Przestało padać o ").endsWith(" - spadło 2,3 mm w 1 h 10 min.");
        assertThat(sent.getAllValues().get(2).text()).isEqualTo("Otwarte, a pada - zamknij je.");
    }

    //without anything but the category: the dishwasher finished, as the task words it
    @Test
    void should_post_the_default_household_test_message() {
        when(discordBotService.sendHouseholdMessage(any(), any())).thenReturn(Mono.empty());

        webTestClient.get()
            .uri("/skippy?category=household")
            .exchange()
            .expectStatus().isOk();

        final ArgumentCaptor<HouseholdMessage> sent = ArgumentCaptor.forClass(HouseholdMessage.class);
        verify(discordBotService).sendHouseholdMessage(any(), sent.capture());
        assertThat(sent.getValue().text()).isEqualTo("Zmywarka skończyła pracę - czas ją opróżnić.");
    }

    // HAS-275: sms=true while the SMS is switched off is refused, and nothing is posted
    @Test
    void should_refuse_an_sms_test_while_the_sms_is_switched_off() {
        webTestClient.get()
            .uri("/skippy?category=household&sms=true")
            .exchange()
            .expectStatus().isEqualTo(409);

        verifyNoInteractions(discordBotService);
    }

    // HAS-335: the same for the smoke test of a marked alert
    @Test
    void should_refuse_a_marked_alert_test_while_the_sms_is_switched_off() {
        webTestClient.get()
            .uri("/skippy?message=The grid is lost&sms=true")
            .exchange()
            .expectStatus().isEqualTo(409);

        verifyNoInteractions(discordBotService);
    }

    //the household parameters belong to the household mapping: an alert call is not checked against them
    @Test
    void should_send_an_alert_whatever_household_parameters_come_with_it() {
        when(discordBotService.sendMessage(NotificationLevel.INFO, "test message")).thenReturn(Mono.empty());

        webTestClient.get()
            .uri("/skippy?message=test message&reminder=abc&subject=ab")
            .exchange()
            .expectStatus().isOk();

        verify(discordBotService).sendMessage(NotificationLevel.INFO, "test message");
        verify(discordBotService, never()).sendHouseholdMessage(any(), any());
    }

    //an alert without its text, a household test message out of bounds or of an unknown event
    @ParameterizedTest
    @ValueSource(strings = {
        "/skippy",
        "/skippy?category=household&reminder=11",
        "/skippy?category=household&subject=ab",
        "/skippy?category=household&member=ab",
        "/skippy?category=household&event=appliance exploded"
    })
    void should_refuse_a_request_it_cannot_send_with_400(final String uri) {
        webTestClient.get()
            .uri(uri)
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(discordBotService);
    }
}