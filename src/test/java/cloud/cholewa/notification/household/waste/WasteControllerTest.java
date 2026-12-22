package cloud.cholewa.notification.household.waste;

import cloud.cholewa.notification.config.ExceptionHandlerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//The reminders of the waste collections by hand (HAS-626): the pass once, 202 with what it did
@Import(ExceptionHandlerConfig.class)
@WebFluxTest(controllers = WasteController.class)
class WasteControllerTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private WasteReminders reminders;

    @Test
    void should_run_the_pass_once_and_answer_202_with_what_it_did() {
        when(reminders.run()).thenReturn(Mono.just(new WasteReminders.Outcome(4, 1)));

        webTestClient.post().uri("/waste/remind").exchange()
            .expectStatus().isAccepted()
            .expectBody()
            .jsonPath("$.messages").isEqualTo(4)
            .jsonPath("$.marked").isEqualTo(1);

        verify(reminders).run();
    }
}
