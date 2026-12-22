package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteCollection;
import cloud.cholewa.home.model.WasteFraction;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * One reminder of one collection day (HAS-626), and when it is due (owner, 2026-12-22):
 * <ul>
 *   <li>the advance one of a regular day - anything but bulky waste and textiles alone - two days before it;</li>
 *   <li>the advance one of a special day - bulky waste or textiles alone - on the latest Saturday at least two days
 *   before it: 7 days before a Saturday, 5 before a Thursday, 2 before a Monday;</li>
 *   <li>the evening one on the day before the collection, never once the bins were confirmed put out.</li>
 * </ul>
 * Each only between its two times of that day, and never once it is marked in database-service.
 */
record WasteReminder(Kind kind, LocalDate date, List<WasteFraction> fractions) {

    private static final Set<WasteFraction> SPECIAL = Set.of(WasteFraction.BULKY, WasteFraction.TEXTILES);
    private static final int ADVANCE_DAYS = 2;

    /** {@code value} - the kind as database-service marks it. */
    @Getter
    @RequiredArgsConstructor
    enum Kind {
        ADVANCE("advance"), EVENING("evening");

        private final String value;
    }

    /** What tells a reminder from another: a day may get new fractions between two passes. */
    record Key(Kind kind, LocalDate date) {
    }

    Key key() {
        return new Key(kind, date);
    }

    boolean special() {
        return SPECIAL.containsAll(fractions);
    }

    //the advance one of a regular day is the only one a push alone is enough for
    boolean byBoth() {
        return kind == Kind.EVENING || special();
    }

    /** The reminders due at the time given, by the times of the properties, in the order of the days. */
    static List<WasteReminder> due(final List<WasteCollection> collections, final LocalDateTime now,
                                   final WasteProperties properties) {
        return collections.stream()
            .flatMap(collection -> Stream.of(advance(collection), evening(collection))
                .filter(reminder -> !marked(reminder, collection))
                .filter(reminder -> reminder.dueAt(now, properties)))
            .toList();
    }

    LocalDate day() {
        if (kind == Kind.EVENING) {
            return date.minusDays(1);
        }
        final LocalDate latest = date.minusDays(ADVANCE_DAYS);
        return special() ? latest.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY)) : latest;
    }

    private boolean dueAt(final LocalDateTime now, final WasteProperties properties) {
        final boolean advance = kind == Kind.ADVANCE;
        final LocalTime from = advance ? properties.advanceAt() : properties.eveningAt();
        final LocalTime until = advance ? properties.advanceUntil() : properties.eveningUntil();
        return now.toLocalDate().equals(day())
            && !now.toLocalTime().isBefore(from)
            && !now.toLocalTime().isAfter(until);
    }

    private static WasteReminder advance(final WasteCollection collection) {
        return new WasteReminder(Kind.ADVANCE, collection.getDate(), collection.getFractions());
    }

    private static WasteReminder evening(final WasteCollection collection) {
        return new WasteReminder(Kind.EVENING, collection.getDate(), collection.getFractions());
    }

    private static boolean marked(final WasteReminder reminder, final WasteCollection collection) {
        return reminder.kind() == Kind.ADVANCE
            ? collection.getAdvanceRemindedAt() != null
            : collection.getEveningRemindedAt() != null || collection.getPutOutAt() != null;
    }
}
