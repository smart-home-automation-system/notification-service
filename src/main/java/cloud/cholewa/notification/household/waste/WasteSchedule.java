package cloud.cholewa.notification.household.waste;

import cloud.cholewa.commons.scheduling.ScheduledPass;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * The passes of the waste collections (HAS-626), only with {@code household.waste.enabled}; under the test profile
 * nothing is scheduled at all ({@code SchedulingConfig}): the reminders every {@code household.waste.check-every}, and
 * the check that the next year has a schedule at {@code household.waste.schedule-check-at} in the zone of the house.
 * <p>
 * Both bounded at 4 min: three reminders due at once, each a push (15 s) and then an SMS (20 s) with the reads around
 * them, fit well inside - a bound that cuts a pass between a delivered message and its marking is what it must never
 * be. A fixed delay starts the next pass after this one completed, so they never overlap. The first pass waits one
 * delay: during a rollout the old pod, which may be sending the same reminder, is gone by then.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnBooleanProperty("household.waste.enabled")
class WasteSchedule {

    static final Duration LIMIT = Duration.ofMinutes(4);

    private final WasteReminders reminders;
    private final WasteScheduleCheck scheduleCheck;

    @Scheduled(fixedDelayString = "${household.waste.check-every}", initialDelayString = "${household.waste.check-every}")
    Mono<Void> remind() {
        return ScheduledPass.bounded("waste collection reminders", LIMIT, () -> Mono.defer(reminders::run).then());
    }

    @Scheduled(cron = "${household.waste.schedule-check-at}", zone = "${household.waste.zone}")
    Mono<Void> checkSchedule() {
        return ScheduledPass.bounded("waste schedule of the next year", LIMIT, () -> Mono.defer(scheduleCheck::run));
    }
}
