package cloud.cholewa.notification.household.waste;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * The reminders of the waste collections (HAS-626, epic HAS-622), pinned by WasteScheduleTest.<br>
 * {@code enabled} - the pass is scheduled (on in the cluster, off in {@code local}); the manual trigger works either
 * way.<br>
 * {@code checkEvery} - how often a pass looks for a reminder that is due, 1 to 30 min, a bare number in minutes.<br>
 * {@code advanceAt} / {@code advanceUntil} - the advance reminder goes with the first pass between the two, on its
 * day.<br>
 * {@code eveningAt} / {@code eveningUntil} - the evening reminder the same, on the day before the collection.<br>
 * {@code scheduleCheckAt} - when the schedule of the next year is looked for, a cron of Spring in {@code zone}.<br>
 * {@code zone} - the zone of the house: a pod runs in UTC.
 */
@Validated
@ConfigurationProperties(prefix = "household.waste")
public record WasteProperties(
    boolean enabled,
    @NotNull @DurationMin(minutes = 1) @DurationMax(minutes = 30) @DurationUnit(ChronoUnit.MINUTES) Duration checkEvery,
    @NotNull LocalTime advanceAt,
    @NotNull LocalTime advanceUntil,
    @NotNull LocalTime eveningAt,
    @NotNull LocalTime eveningUntil,
    @NotBlank String scheduleCheckAt,
    @NotNull ZoneId zone
) {

    @AssertTrue(message = "advance-until has to be after advance-at by check-every at least")
    boolean isAdvanceWindow() {
        return holdsAPass(advanceAt, advanceUntil);
    }

    @AssertTrue(message = "evening-until has to be after evening-at by check-every at least")
    boolean isEveningWindow() {
        return holdsAPass(eveningAt, eveningUntil);
    }

    //a window shorter than the delay between two passes could fall between them, and its reminder would never go
    private boolean holdsAPass(final LocalTime from, final LocalTime until) {
        return from == null || until == null || checkEvery == null
            || Duration.between(from, until).compareTo(checkEvery) >= 0;
    }
}
