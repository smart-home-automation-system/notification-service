package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteFraction;
import cloud.cholewa.notification.household.PersonalMessage;
import cloud.cholewa.notification.household.waste.WasteReminder.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static cloud.cholewa.home.model.WasteFraction.BIO;
import static cloud.cholewa.home.model.WasteFraction.BULKY;
import static cloud.cholewa.home.model.WasteFraction.CHRISTMAS_TREES;
import static cloud.cholewa.home.model.WasteFraction.MIXED;
import static cloud.cholewa.home.model.WasteFraction.SELECTIVE;
import static cloud.cholewa.home.model.WasteFraction.TEXTILES;
import static org.assertj.core.api.Assertions.assertThat;

//The words of the waste collection reminders (HAS-626), written out - the owner's call on a real message
class WasteReminderTextTest {

    private static final LocalDate MONDAY = LocalDate.of(2027, 1, 11);
    private static final LocalDate SATURDAY = LocalDate.of(2027, 4, 24);
    private static final LocalDate THURSDAY = LocalDate.of(2027, 3, 18);

    private static PersonalMessage message(final Kind kind, final LocalDate date, final WasteFraction... fractions) {
        return WasteReminderText.of(new WasteReminder(kind, date, List.of(fractions)));
    }

    //the push goes by itself, tagged by the day, and opens the start page
    @Test
    void should_word_the_advance_reminder_of_a_regular_day() {
        final String text = "W poniedziałek (11.01) odbiór odpadów: zmieszane, segregowane, bio.";

        assertThat(message(Kind.ADVANCE, MONDAY, BIO, MIXED, SELECTIVE))
            .isEqualTo(new PersonalMessage("Odbiór odpadów", text, text, "waste-2027-01-11", "/", false));
    }

    //it asks for the confirmation, so it stays on the screen; the same tag replaces the advance one
    @Test
    void should_word_the_evening_reminder_of_a_regular_day() {
        final String text = "Jutro odbiór odpadów: zmieszane, segregowane, bio. Wystaw je do 7:00 i potwierdź w aplikacji.";

        assertThat(message(Kind.EVENING, MONDAY, MIXED, SELECTIVE, BIO))
            .isEqualTo(new PersonalMessage("Wystaw odpady", text, text, "waste-2027-01-11", "/", true));
    }

    @Test
    void should_word_the_bulky_waste_and_the_textiles() {
        assertThat(message(Kind.ADVANCE, SATURDAY, BULKY).text()).isEqualTo("W sobotę (24.04) odbiór gabarytów. Bez AGD, "
            + "RTV, opon i odpadów poremontowych - te przyjmuje PSZOK.");
        assertThat(message(Kind.EVENING, SATURDAY, BULKY).text()).isEqualTo("Jutro odbiór gabarytów. Bez AGD, RTV, opon i "
            + "odpadów poremontowych - te przyjmuje PSZOK. Wystaw je do 7:00 i potwierdź w aplikacji.");
        assertThat(message(Kind.ADVANCE, THURSDAY, TEXTILES).text()).isEqualTo("W czwartek (18.03) odbiór odzieży i "
            + "tekstyliów - w workach z etykietą Odzież/Tekstylia.");
        assertThat(message(Kind.ADVANCE, THURSDAY, TEXTILES, BULKY).text()).isEqualTo("W czwartek (18.03) odbiór gabarytów "
            + "oraz odzieży i tekstyliów. Gabaryty bez AGD, RTV, opon i odpadów poremontowych, tekstylia w workach z "
            + "etykietą Odzież/Tekstylia.");
    }

    @Test
    void should_append_the_christmas_trees_and_the_special_fractions_to_a_regular_day() {
        assertThat(message(Kind.ADVANCE, MONDAY, CHRISTMAS_TREES, MIXED).text())
            .isEqualTo("W poniedziałek (11.01) odbiór odpadów: zmieszane, choinki (bez folii i doniczek).");
        assertThat(message(Kind.ADVANCE, MONDAY, TEXTILES, BULKY, BIO).text())
            .isEqualTo("W poniedziałek (11.01) odbiór odpadów: bio, gabaryty, odzież i tekstylia.");
    }

    @ParameterizedTest
    @CsvSource({
        "2027-01-11, W poniedziałek (11.01)", "2027-01-12, We wtorek (12.01)", "2027-01-13, W środę (13.01)",
        "2027-01-14, W czwartek (14.01)", "2027-01-15, W piątek (15.01)", "2027-01-16, W sobotę (16.01)",
        "2027-01-17, W niedzielę (17.01)"
    })
    void should_name_every_day_of_the_week(final LocalDate date, final String expected) {
        assertThat(message(Kind.ADVANCE, date, MIXED).text()).isEqualTo(expected + " odbiór odpadów: zmieszane.");
    }

    //every set of fractions, on the day with the longest name, in both kinds: three parts of a Unicode SMS at most
    @Test
    void should_never_be_longer_than_three_parts_of_an_sms() {
        assertThat(IntStream.range(1, 1 << WasteFraction.values().length).boxed()
            .map(set -> Arrays.stream(WasteFraction.values()).filter(one -> (set & 1 << one.ordinal()) != 0).toList())
            .flatMap(set -> Arrays.stream(Kind.values()).map(kind -> new WasteReminder(kind, MONDAY, set)))
            .map(WasteReminderText::of))
            .hasSize(126)
            .allSatisfy(message -> assertThat(message.sms().codePointCount(0, message.sms().length()))
                .isLessThanOrEqualTo(WasteReminderText.MAX_CODE_POINTS));
    }
}
