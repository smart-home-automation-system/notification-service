package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteCollection;
import cloud.cholewa.home.model.WasteFraction;
import cloud.cholewa.notification.model.NotificationLevel;
import cloud.cholewa.notification.service.NotificationMessageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//The schedule of the next year missing in December (HAS-626): a WARN on the technical channel, never an error
@ExtendWith(OutputCaptureExtension.class)
class WasteScheduleCheckTest {

    private static final LocalDate NEXT_YEAR = LocalDate.of(2028, 1, 1);

    private final WasteCollectionsClient collections = mock(WasteCollectionsClient.class);
    private final NotificationMessageService notifications = mock(NotificationMessageService.class);
    private WasteScheduleCheck sut;

    @BeforeEach
    void setUp() {
        when(notifications.processMessage(any(), anyString(), anyBoolean())).thenReturn(Mono.empty());
        sut = new WasteScheduleCheck(collections, notifications,
            Clock.fixed(Instant.parse("2027-12-01T08:00:00Z"), ZoneId.of("Europe/Warsaw")));
    }

    @Test
    void should_warn_when_no_collection_of_the_next_year_is_stored() {
        when(collections.collections(NEXT_YEAR, LocalDate.of(2029, 1, 1))).thenReturn(Mono.just(List.of()));

        sut.run().as(StepVerifier::create).verifyComplete();

        verify(notifications).processMessage(NotificationLevel.WARN, "No waste collection of 2028 is stored: without the "
            + "schedule nobody is reminded from January. Import the new leaflet with the waste-schedule skill.", false);
    }

    @Test
    void should_say_nothing_when_the_next_year_is_stored() {
        when(collections.collections(any(), any())).thenReturn(Mono.just(List.of(
            new WasteCollection().date(LocalDate.of(2028, 1, 10)).fractions(List.of(WasteFraction.MIXED)))));

        sut.run().as(StepVerifier::create).verifyComplete();
        verifyNoInteractions(notifications);
    }

    //a schedule that cannot be read is not a missing one
    @Test
    void should_log_a_failed_check_and_complete(final CapturedOutput output) {
        when(collections.collections(any(), any())).thenReturn(Mono.error(new IllegalStateException("answered 503")));

        sut.run().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(notifications);
        assertThat(output).contains("The check of the waste collection schedule of the next year failed");
    }
}
