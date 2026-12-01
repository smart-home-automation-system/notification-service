package cloud.cholewa.notification.household.sms;

import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.notification.household.HouseholdMessage;
import cloud.cholewa.notification.household.HouseholdMessages;
import cloud.cholewa.notification.model.NotificationLevel;

/**
 * The text of a household SMS (HAS-275): the sentence of the Discord message, cut to {@link #MAX_LENGTH}
 * characters where longer - by code points, so that no character is cut in half. The Polish letters make it
 * a Unicode SMS (70 characters a part), so a long sentence goes in up to three parts; the sentences of
 * {@code HouseholdMessages} stay well below that.
 */
final class SmsText {

    static final int MAX_LENGTH = 160;
    private static final String CUT = "…";
    private static final String GSM_CUT = "...";

    private SmsText() {
    }

    /**
     * The SMS of a household notification - one rule for the transport and the smoke test: the sentence of a garage
     * gate does not name the gate, nor that of a fire alarm the fire, nor that of load shedding (HAS-522) the battery,
     * nor that of a room opening (HAS-546) the window or the door, nor that of the driveway gate (HAS-551) the gate, so
     * its title goes before it; every other sentence names its subject.
     */
    static String of(final HouseholdNotification notification, final HouseholdMessage message) {
        return HouseholdMessages.isGarageGate(notification) || HouseholdMessages.isFire(notification)
            || HouseholdMessages.isLoadShedding(notification) || HouseholdMessages.isRoomOpening(notification)
            || HouseholdMessages.isDrivewayGate(notification)
            ? titled(message)
            : of(message);
    }

    static String of(final HouseholdMessage message) {
        return cut(message.text().strip(), CUT);
    }

    /**
     * A message whose sentence does not name its subject (HAS-472, a garage gate: "Otwarta od 15 min ...") - the title
     * before it, {@code Brama garażowa Kate: Otwarta od 15 min ...}, so that the SMS says which gate.
     */
    static String titled(final HouseholdMessage message) {
        return cut(message.title().strip() + ": " + message.text().strip(), CUT);
    }

    /**
     * The SMS of a marked alert or info (HAS-335): the level as the Discord embed titles it, then the message -
     * {@code ERROR: The grid is lost}. Only characters of the basic GSM alphabet are added - no brackets (an
     * escape each, two of 160) and the cut marked with three dots, not {@code …} (outside GSM, it would make the
     * SMS Unicode, 70 characters a part): a message of GSM characters stays one part, cut or not. One character
     * outside GSM in the message itself ({@code °}, a Polish letter) makes it Unicode, up to three parts.
     */
    static String of(final NotificationLevel level, final String message) {
        return cut(level.name() + ": " + message.strip(), GSM_CUT);
    }

    private static String cut(final String text, final String marker) {
        if (text.codePointCount(0, text.length()) <= MAX_LENGTH) {
            return text;
        }
        final int end = text.offsetByCodePoints(0, MAX_LENGTH - marker.length());
        return text.substring(0, end) + marker;
    }
}
