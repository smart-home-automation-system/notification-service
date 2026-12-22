package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteCollection;
import cloud.cholewa.home.model.WasteFraction;
import cloud.cholewa.notification.household.waste.WasteReminder.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

//When a reminder of a waste collection is due (HAS-626, owner 2026-12-22): the day of each, both windows, the marks
class WasteReminderTest {

    private static final WasteProperties PROPERTIES = new WasteProperties(true, Duration.ofMinutes(5),
        LocalTime.of(9, 0), LocalTime.of(20, 0), LocalTime.of(19, 0), LocalTime.of(22, 0), "0 0 9 1,15 12 *",
        ZoneId.of("Europe/Warsaw"));
    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 11);

    private static WasteCollection regular() {
        return new WasteCollection().date(MONDAY).fractions(List.of(WasteFraction.MIXED, WasteFraction.BIO));
    }

    private static List<Kind> dueAt(final WasteCollection collection, final String time) {
        return WasteReminder.due(List.of(collection), LocalDateTime.parse(time), PROPERTIES).stream()
            .map(WasteReminder::kind)
            .toList();
    }

    //a regular day two days before; a special one on the latest Saturday at least two days before
    @ParameterizedTest
    @CsvSource({
        "2027-01-11, MIXED,           2027-01-09", //a Monday
        "2027-05-08, SELECTIVE,       2027-05-06", //a regular day on a Saturday
        "2027-03-18, BIO,             2027-03-16", //a Thursday
        "2027-01-11, CHRISTMAS_TREES, 2027-01-09",
        "2027-04-24, BULKY,           2027-04-17", //a Saturday: 7 days
        "2027-03-18, TEXTILES,        2027-03-13", //a Thursday: 5 days
        "2027-01-11, BULKY,           2027-01-09", //a Monday: 2 days
        "2027-04-25, BULKY,           2027-04-17"  //a Sunday: the Saturday before it is too late
    })
    void should_remind_in_advance_on_the_day_of_the_rule(
        final LocalDate collection, final WasteFraction fraction, final LocalDate expected) {
        assertThat(new WasteReminder(Kind.ADVANCE, collection, List.of(fraction)).day()).isEqualTo(expected);
        assertThat(new WasteReminder(Kind.EVENING, collection, List.of(fraction)).day()).isEqualTo(collection.minusDays(1));
    }

    //bulky waste collected with the regular fractions is a regular day; bulky and textiles together a special one
    @Test
    void should_take_a_day_as_special_only_when_nothing_regular_is_collected() {
        assertThat(new WasteReminder(Kind.ADVANCE, MONDAY, List.of(WasteFraction.BULKY, WasteFraction.MIXED)).special())
            .isFalse();
        assertThat(new WasteReminder(Kind.ADVANCE, MONDAY, List.of(WasteFraction.BULKY, WasteFraction.TEXTILES)).special())
            .isTrue();
    }

    @Test
    void should_send_a_push_alone_only_in_advance_of_a_regular_day() {
        assertThat(new WasteReminder(Kind.ADVANCE, MONDAY, List.of(WasteFraction.MIXED)).byBoth()).isFalse();
        assertThat(new WasteReminder(Kind.ADVANCE, MONDAY, List.of(WasteFraction.BULKY)).byBoth()).isTrue();
        assertThat(new WasteReminder(Kind.EVENING, MONDAY, List.of(WasteFraction.MIXED)).byBoth()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "2027-01-08T12:00:00, false",
        "2027-01-09T08:59:59, false",
        "2027-01-09T09:00:00, true",
        "2027-01-09T20:00:00, true",
        "2027-01-09T20:00:01, false"
    })
    void should_remind_in_advance_only_between_its_times(final String time, final boolean due) {
        assertThat(dueAt(regular(), time)).isEqualTo(due ? List.of(Kind.ADVANCE) : List.of());
    }

    //never on the morning of the collection
    @ParameterizedTest
    @CsvSource({
        "2027-01-10T18:59:59, false",
        "2027-01-10T19:00:00, true",
        "2027-01-10T22:00:00, true",
        "2027-01-10T22:00:01, false",
        "2027-01-11T06:30:00, false",
        "2027-01-11T19:30:00, false"
    })
    void should_remind_in_the_evening_only_between_its_times(final String time, final boolean due) {
        assertThat(dueAt(regular(), time)).isEqualTo(due ? List.of(Kind.EVENING) : List.of());
    }

    @Test
    void should_never_remind_twice_nor_in_the_evening_once_the_bins_are_out() {
        final LocalDateTime earlier = LocalDateTime.of(2027, 1, 9, 9, 3);

        assertThat(dueAt(regular().advanceRemindedAt(earlier), "2027-01-09T10:00:00")).isEmpty();
        assertThat(dueAt(regular().advanceRemindedAt(earlier), "2027-01-10T19:00:00")).containsExactly(Kind.EVENING);
        assertThat(dueAt(regular().eveningRemindedAt(earlier), "2027-01-10T19:30:00")).isEmpty();
        assertThat(dueAt(regular().putOutAt(earlier), "2027-01-10T19:00:00")).isEmpty();
    }
}
