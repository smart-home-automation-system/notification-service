package cloud.cholewa.notification.household.waste;

import cloud.cholewa.notification.model.NotificationLevel;
import cloud.cholewa.notification.service.NotificationMessageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * The schedule of the next year is missing (HAS-626): the collections come from a yearly leaflet, so without its import
 * the reminders would simply stop in January. In December a WARN on the technical Discord channel - in English, as
 * everything there - while no collection of the next year is stored. Never fails: a read or a post that failed is an
 * ERROR, and the second check of the month is the next attempt.
 */
@Slf4j
@Component
class WasteScheduleCheck {

    private final WasteCollectionsClient collections;
    private final NotificationMessageService notifications;
    private final Clock clock;

    WasteScheduleCheck(
        final WasteCollectionsClient collections,
        final NotificationMessageService notifications,
        @Qualifier("wasteClock") final Clock clock
    ) {
        this.collections = collections;
        this.notifications = notifications;
        this.clock = clock;
    }

    Mono<Void> run() {
        return Mono.defer(this::check)
            .onErrorResume(failure -> {
                log.error("The check of the waste collection schedule of the next year failed - {}: {}",
                    failure.getClass().getSimpleName(), failure.getMessage());
                return Mono.empty();
            });
    }

    private Mono<Void> check() {
        final LocalDate nextYear = LocalDate.now(clock).withDayOfYear(1).plusYears(1);
        return collections.collections(nextYear, nextYear.plusYears(1))
            .doOnNext(found -> log.info("Waste collections of {} stored: {}", nextYear.getYear(), found.size()))
            .filter(List::isEmpty)
            .flatMap(none -> warn(nextYear.getYear()));
    }

    private Mono<Void> warn(final int year) {
        return notifications.processMessage(NotificationLevel.WARN, ("No waste collection of %d is stored: without the "
            + "schedule nobody is reminded from January. Import the new leaflet with the waste-schedule skill.")
            .formatted(year), false);
    }
}
