package cloud.cholewa.notification.household.push;

import cloud.cholewa.home.model.HouseholdEvent;
import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.notification.household.HouseholdMessage;
import cloud.cholewa.notification.household.PersonalMessage;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import cloud.cholewa.notification.household.HouseholdMessages;

/**
 * What the installed application receives (HAS-276), in the shape the service worker of Angular shows
 * by itself: {@code {"notification": {title, body, tag, data}}} - the worker calls {@code showNotification}
 * with it and, on a tap, opens {@code data.onActionClick.default.url} (the page where the household
 * acknowledges, or the start page - the weather page for the rain, HAS-636). The application (HAS-284) therefore needs no worker of its own.
 * <p>
 * {@code tag} is {@code appliance-<deviceId>}: a reminder replaces the notification of the same appliance
 * on the phone instead of stacking under it, and so does the acknowledgement. The words are those of
 * the Discord message - one composition, {@link HouseholdMessages}.
 */
final class PushPayload {

    static final String START_PAGE = "/";
    static final String WEATHER_PAGE = "/weather";

    private PushPayload() {
    }

    //the smog (HAS-430) has its own tag: the end replaces the warning of the same sensor; a ring (HAS-451) replaces
    //the ring before it on the phone and sounds again
    static String tagOf(final HouseholdNotification notification) {
        final String kind = switch (notification.getEvent()) {
            case SMOG_WARNING, SMOG_OVER -> "smog-";
            case DOORBELL_RINGING -> "doorbell-";
            case GATE_OPENED -> "gate-";
            //a repeat of an alarm or the warning of the same garage gate replaces the one before it (HAS-472)
            case GARAGE_GATE_OPEN_COLD, GARAGE_GATE_OPEN_EMPTY_HOUSE, GARAGE_GATE_OPEN_LONG, GARAGE_GATE_CLOSED ->
                "garage-gate-";
            //a repeat of the alarm of the driveway gate replaces the one before it (HAS-551)
            case DRIVEWAY_GATE_OPEN_LONG, DRIVEWAY_GATE_CLOSED -> "driveway-gate-";
            case APPLIANCE_FINISHED, APPLIANCE_REMINDER, APPLIANCE_ACKNOWLEDGED -> "appliance-";
            //the end of a fire alarm replaces the alarm of the same detector (HAS-462)
            case FIRE_ALARM, FIRE_ALARM_OVER -> "fire-";
            //one notification of load shedding on the phone (HAS-522): a load still at work and the end replace the start
            //a load cut after its work (HAS-566) is never pushed - named for the switch to be exhaustive
            case LOAD_SHEDDING_STARTED, LOAD_SHEDDING_DEVICE_RUNNING, LOAD_SHEDDING_OVER, LOAD_SHEDDING_DEVICE_CUT ->
                "load-shedding-";
            //a repeat of the alarm of the same sensor replaces the one before it (HAS-546)
            case ROOM_OPENING_OPEN_COLD, ROOM_OPENING_CLOSED -> "room-opening-";
            //one notification of a session of the sauna on the phone (HAS-590): ready or not warming up replaces the start
            case SAUNA_STARTED, SAUNA_READY, SAUNA_HEATING_STALLED -> "sauna-";
            //the end of the rain replaces its start (HAS-636); an opening opened while it rains has a tag of its own,
            //so neither hides the other, nor the alarm of the cold of the same sensor
            case RAIN_STARTED, RAIN_OVER -> "rain-";
            case ROOM_OPENING_OPEN_RAIN -> "rain-opening-";
        };
        return kind + notification.getDeviceId();
    }

    /**
     * A message for one member (HAS-416, the household requests): its own tag and page; it sounds again when it
     * replaces an older one, and stays on the screen until clicked when it asks for something.
     */
    static byte[] personal(final PersonalMessage message, final JsonMapper jsonMapper) {
        final String path = message.path() == null ? START_PAGE : message.path();
        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("path", path);
        data.put("onActionClick", Map.of("default", Map.of("operation", "navigateLastFocusedOrOpen", "url", path)));
        final Map<String, Object> shown = new LinkedHashMap<>();
        shown.put("title", message.title());
        shown.put("body", message.text());
        shown.put("tag", message.tag());
        shown.put("renotify", true);
        shown.put("requireInteraction", message.sticky());
        shown.put("data", data);
        return jsonMapper.writeValueAsBytes(Map.of("notification", shown));
    }

    static byte[] of(final HouseholdNotification notification, final HouseholdMessage message, final JsonMapper jsonMapper) {
        final String path = pageOf(notification);

        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("path", path);
        data.put("onActionClick", Map.of("default", Map.of("operation", "navigateLastFocusedOrOpen", "url", path)));

        final Map<String, Object> shown = new LinkedHashMap<>();
        shown.put("title", message.title());
        shown.put("body", message.text());
        shown.put("tag", tagOf(notification));
        //a reminder that replaces the notification sounds again - it is meant to; the acknowledgement replaces
        //it silently: nobody has to act on it, and it may come late in the evening
        shown.put("renotify", !isQuiet(notification));
        // and it stays on the screen until somebody clicks or closes it (owner, 2026-10-26: a banner of Chrome
        // went after a few seconds) - the acknowledgement does not wait; iOS ignores the option
        shown.put("requireInteraction", !isQuiet(notification));
        shown.put("data", data);

        return jsonMapper.writeValueAsBytes(Map.of("notification", shown));
    }

    //the page the publisher names; without one the rain (HAS-636) opens the weather page, everything else the start page
    private static String pageOf(final HouseholdNotification notification) {
        if (notification.getAcknowledgePath() != null) {
            return notification.getAcknowledgePath();
        }
        return HouseholdMessages.isRain(notification) ? WEATHER_PAGE : START_PAGE;
    }

    //what nobody has to act on: the acknowledgement, and the end of the smog (HAS-430), of a fire alarm (HAS-462), of
    //load shedding (HAS-522) or of the rain (HAS-636) -
    //good news, it replaces the warning silently and goes by itself
    private static boolean isQuiet(final HouseholdNotification notification) {
        return notification.getEvent() == HouseholdEvent.APPLIANCE_ACKNOWLEDGED
            || notification.getEvent() == HouseholdEvent.SMOG_OVER
            || notification.getEvent() == HouseholdEvent.FIRE_ALARM_OVER
            || notification.getEvent() == HouseholdEvent.LOAD_SHEDDING_OVER
            || notification.getEvent() == HouseholdEvent.RAIN_OVER;
    }
}
