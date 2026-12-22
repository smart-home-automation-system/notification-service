package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteFraction;
import cloud.cholewa.notification.household.PersonalMessage;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The words of the reminders of a waste collection (HAS-626), in Polish - the owner's call on a real message, written
 * out in WasteReminderTextTest. The push and the SMS say the same. Every text there can be stays within three parts of
 * a Unicode SMS (201 code points, as the household requests) - nothing is ever cut; the test goes through them all.
 * <p>
 * One tag a collection day, so the evening reminder replaces the advance one on the phone; a tap opens the start page:
 * the strip of the dashboard is on every page. The evening one asks for the confirmation, so it stays on the screen.
 */
final class WasteReminderText {

    static final int MAX_CODE_POINTS = 201;
    static final String START_PAGE = "/";

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM");
    private static final String PUT_OUT = " Wystaw je do 7:00 i potwierdź w aplikacji.";

    private WasteReminderText() {
    }

    static PersonalMessage of(final WasteReminder reminder) {
        final boolean evening = reminder.kind() == WasteReminder.Kind.EVENING;
        final String when = evening ? "Jutro" : whenOf(reminder.date());
        final String text = when + " " + whatOf(reminder) + (evening ? PUT_OUT : "");
        return new PersonalMessage(evening ? "Wystaw odpady" : "Odbiór odpadów", text, text, "waste-" + reminder.date(),
            START_PAGE, evening);
    }

    private static String whenOf(final LocalDate date) {
        return weekday(date.getDayOfWeek()) + " (" + DAY.format(date) + ")";
    }

    private static String weekday(final DayOfWeek day) {
        return switch (day) {
            case MONDAY -> "W poniedziałek";
            case TUESDAY -> "We wtorek";
            case WEDNESDAY -> "W środę";
            case THURSDAY -> "W czwartek";
            case FRIDAY -> "W piątek";
            case SATURDAY -> "W sobotę";
            case SUNDAY -> "W niedzielę";
        };
    }

    private static String whatOf(final WasteReminder reminder) {
        final List<WasteFraction> fractions = reminder.fractions();
        if (!reminder.special()) {
            return "odbiór odpadów: " + listOf(fractions) + ".";
        }
        if (!fractions.contains(WasteFraction.TEXTILES)) {
            return "odbiór gabarytów. Bez AGD, RTV, opon i odpadów poremontowych - te przyjmuje PSZOK.";
        }
        if (!fractions.contains(WasteFraction.BULKY)) {
            return "odbiór odzieży i tekstyliów - w workach z etykietą Odzież/Tekstylia.";
        }
        return "odbiór gabarytów oraz odzieży i tekstyliów. Gabaryty bez AGD, RTV, opon i odpadów poremontowych, "
            + "tekstylia w workach z etykietą Odzież/Tekstylia.";
    }

    //in the order of the leaflet, the Christmas trees last, whatever order database-service answers
    private static String listOf(final List<WasteFraction> fractions) {
        return fractions.stream().distinct().sorted().map(WasteReminderText::nameOf).collect(Collectors.joining(", "));
    }

    private static String nameOf(final WasteFraction fraction) {
        return switch (fraction) {
            case MIXED -> "zmieszane";
            case SELECTIVE -> "segregowane";
            case BIO -> "bio";
            case BULKY -> "gabaryty";
            case TEXTILES -> "odzież i tekstylia";
            case CHRISTMAS_TREES -> "choinki (bez folii i doniczek)";
        };
    }
}
